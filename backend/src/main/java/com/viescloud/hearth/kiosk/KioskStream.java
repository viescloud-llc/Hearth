package com.viescloud.hearth.kiosk;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import com.viescloud.hearth.calendar.CalendarAccess;
import com.viescloud.hearth.calendar.CalendarChanged;
import com.viescloud.hearth.connection.Shares.SharesChanged;
import com.viescloud.hearth.household.HouseholdDeleted;
import com.viescloud.hearth.kiosk.Kiosks.DeviceApproved;
import com.viescloud.hearth.kiosk.Kiosks.DeviceRevoked;
import com.viescloud.hearth.view.Views.FamilyViewChanged;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Tells kiosks when to look again. Each paired device keeps one long-lived connection open; whenever
 * something its household can see has changed, it receives a short "changed" message and reloads.
 * The message carries no data, so nothing needs protecting beyond the connection itself.
 */
@Component
class KioskStream {

	private record Listener(UUID deviceId, UUID householdId, SseEmitter emitter) {
	}

	private final List<Listener> listeners = new CopyOnWriteArrayList<>();

	private final CalendarAccess access;

	KioskStream(CalendarAccess access) {
		this.access = access;
	}

	SseEmitter open(UUID deviceId, UUID householdId) {
		// No server-side timeout: the device keeps the connection for as long as it is switched on.
		SseEmitter emitter = new SseEmitter(0L);
		Listener listener = new Listener(deviceId, householdId, emitter);
		emitter.onCompletion(() -> this.listeners.remove(listener));
		emitter.onTimeout(() -> this.listeners.remove(listener));
		emitter.onError(error -> this.listeners.remove(listener));
		this.listeners.add(listener);
		send(listener, "connected");
		return emitter;
	}

	int connected(UUID householdId) {
		return (int) this.listeners.stream().filter(listener -> listener.householdId().equals(householdId)).count();
	}

	// Calendar data is announced only once the change is committed, so the reload sees it.
	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
	void onCalendarChanged(CalendarChanged event) {
		this.access.householdsSeeing(event.calendarId()).forEach(this::changed);
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
	void onSharesChanged(SharesChanged event) {
		changed(event.householdId());
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
	void onFamilyViewChanged(FamilyViewChanged event) {
		changed(event.householdId());
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
	void onDeviceApproved(DeviceApproved event) {
		this.listeners.stream().filter(listener -> listener.deviceId().equals(event.deviceId())).forEach(
				listener -> send(listener, "changed"));
	}

	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
	void onDeviceRevoked(DeviceRevoked event) {
		close(listener -> listener.deviceId().equals(event.deviceId()));
	}

	@EventListener
	void onHouseholdDeleted(HouseholdDeleted event) {
		close(listener -> listener.householdId().equals(event.householdId()));
	}

	/**
	 * Keeps idle connections open through proxies, finds the ones whose device has gone away, and lets
	 * a device notice a connection that died silently: it expects to hear something this often.
	 */
	@Scheduled(fixedRate = 15_000)
	void heartbeat() {
		this.listeners.forEach(listener -> send(listener, "ping"));
	}

	private void changed(UUID householdId) {
		this.listeners.stream()
			.filter(listener -> listener.householdId().equals(householdId))
			.forEach(listener -> send(listener, "changed"));
	}

	private void close(java.util.function.Predicate<Listener> which) {
		for (Listener listener : this.listeners) {
			if (which.test(listener)) {
				send(listener, "revoked");
				listener.emitter().complete();
				this.listeners.remove(listener);
			}
		}
	}

	private void send(Listener listener, String name) {
		try {
			listener.emitter().send(SseEmitter.event().name(name).data(""));
		}
		catch (IOException | IllegalStateException ex) {
			this.listeners.remove(listener);
		}
	}

}
