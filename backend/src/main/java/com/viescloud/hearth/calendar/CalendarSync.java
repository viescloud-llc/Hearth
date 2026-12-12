package com.viescloud.hearth.calendar;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.viescloud.hearth.calendar.CalendarProvider.AccessRejectedException;
import com.viescloud.hearth.calendar.CalendarProvider.CalendarGoneException;
import com.viescloud.hearth.calendar.CalendarProvider.EventPage;
import com.viescloud.hearth.calendar.CalendarProvider.ProviderCalendar;
import com.viescloud.hearth.calendar.CalendarProvider.ProviderEvent;
import com.viescloud.hearth.calendar.CalendarProvider.SyncPositionLostException;
import com.viescloud.hearth.calendar.CalendarStore.StoredCalendar;
import com.viescloud.hearth.connection.Connection;
import com.viescloud.hearth.connection.ConnectionEstablished;
import com.viescloud.hearth.connection.ConnectionUnavailableException;
import com.viescloud.hearth.connection.Connections;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Keeps Hearth's copy in step with the providers: the list of calendars of each connection, and each
 * calendar's events, incrementally where the provider allows.
 */
@Service
public class CalendarSync {

	private static final Logger log = LoggerFactory.getLogger(CalendarSync.class);

	private final Connections connections;

	private final CalendarStore store;

	private final Map<String, CalendarProvider> providers;

	/** One refresh per connection at a time; a second request simply waits for the first. */
	private final Map<UUID, Object> locks = new ConcurrentHashMap<>();

	CalendarSync(Connections connections, CalendarStore store, List<CalendarProvider> providers) {
		this.connections = connections;
		this.store = store;
		this.providers = providers.stream().collect(Collectors.toMap(CalendarProvider::id, Function.identity()));
	}

	/** A newly connected account is copied in the background, so the person is not kept waiting. */
	@Async
	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	void onConnectionEstablished(ConnectionEstablished event) {
		refreshQuietly(event.connectionId());
	}

	@Scheduled(fixedDelayString = "${hearth.sync.interval}", initialDelayString = "${hearth.sync.initial-delay}")
	void refreshAll() {
		for (Connection connection : this.connections.active()) {
			refreshQuietly(connection.id());
		}
	}

	private void refreshQuietly(UUID connectionId) {
		try {
			refresh(connectionId);
		}
		catch (ConnectionUnavailableException ex) {
			// Already recorded on the connection and reported to its owner.
		}
		catch (RuntimeException ex) {
			log.warn("Refreshing connection {} failed; it will be tried again on the next round", connectionId, ex);
		}
	}

	/**
	 * Brings the connection's calendars and events up to date.
	 * @throws ConnectionUnavailableException when the provider has withdrawn access
	 */
	public void refresh(UUID connectionId) {
		synchronized (this.locks.computeIfAbsent(connectionId, id -> new Object())) {
			Connection connection = this.connections.find(connectionId).orElse(null);
			if (connection == null) {
				this.locks.remove(connectionId);
				return;
			}
			CalendarProvider provider = this.providers.get(connection.provider());
			try {
				refresh(connectionId, provider);
			}
			catch (AccessRejectedException ex) {
				// The token was withdrawn before its stated expiry: get a new one and try once more.
				this.connections.discardAccessToken(connectionId);
				refresh(connectionId, provider);
			}
		}
	}

	/**
	 * Brings one calendar's events up to date, for use around an edit. Quicker than a whole
	 * connection, and does not look for new or removed calendars.
	 */
	public void refreshCalendar(UUID calendarId) {
		StoredCalendar calendar = this.store.find(calendarId).orElse(null);
		if (calendar == null) {
			return;
		}
		UUID connectionId = calendar.connectionId();
		synchronized (this.locks.computeIfAbsent(connectionId, id -> new Object())) {
			Connection connection = this.connections.find(connectionId).orElse(null);
			if (connection == null) {
				return;
			}
			CalendarProvider provider = this.providers.get(connection.provider());
			// Read again inside the lock: another refresh may just have moved the sync position.
			StoredCalendar current = this.store.find(calendarId).orElse(null);
			if (current == null) {
				return;
			}
			try {
				refreshEvents(provider, this.connections.accessToken(connectionId), current);
			}
			catch (AccessRejectedException ex) {
				this.connections.discardAccessToken(connectionId);
				refreshEvents(provider, this.connections.accessToken(connectionId), current);
			}
			catch (CalendarGoneException ex) {
				this.store.deleteCalendar(calendarId);
			}
		}
	}

	/** The provider that serves a connection. */
	CalendarProvider providerOf(Connection connection) {
		return this.providers.get(connection.provider());
	}

	private void refresh(UUID connectionId, CalendarProvider provider) {
		String token = this.connections.accessToken(connectionId);
		// Calendars the account can only see as free/busy blocks carry no events to copy.
		List<ProviderCalendar> calendars = provider.listCalendars(token)
			.stream()
			.filter(calendar -> calendar.access() != null)
			.toList();
		this.store.replaceCalendarList(connectionId, calendars);
		for (StoredCalendar calendar : this.store.calendarsOf(connectionId)) {
			try {
				refreshEvents(provider, token, calendar);
			}
			catch (CalendarGoneException ex) {
				this.store.deleteCalendar(calendar.id());
			}
		}
	}

	private void refreshEvents(CalendarProvider provider, String token, StoredCalendar calendar) {
		String syncToken = calendar.syncToken();
		Listing listing;
		try {
			listing = list(provider, token, calendar.providerCalendarId(), syncToken);
		}
		catch (SyncPositionLostException ex) {
			syncToken = null;
			listing = list(provider, token, calendar.providerCalendarId(), null);
		}
		this.store.apply(calendar.id(), listing.events(), syncToken == null, listing.nextSyncToken());
	}

	private record Listing(List<ProviderEvent> events, String nextSyncToken) {
	}

	/** Reads every page before anything is stored, so a failure part-way leaves the copy as it was. */
	private static Listing list(CalendarProvider provider, String token, String providerCalendarId, String syncToken) {
		List<ProviderEvent> events = new ArrayList<>();
		String pageToken = null;
		EventPage page;
		do {
			page = provider.listEvents(token, providerCalendarId, syncToken, pageToken);
			events.addAll(page.events());
			pageToken = page.nextPageToken();
		}
		while (pageToken != null);
		return new Listing(events, page.nextSyncToken());
	}

}
