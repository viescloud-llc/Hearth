package com.viescloud.hearth;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.PayloadApplicationEvent;
import org.springframework.context.event.EventListener;

/** Collects the application's own events, published from any thread, so tests can assert on them. */
@TestComponent
public class RecordedEvents {

	private final List<Object> events = new CopyOnWriteArrayList<>();

	@EventListener
	void record(PayloadApplicationEvent<?> event) {
		if (event.getPayload().getClass().getName().startsWith("com.viescloud.hearth")) {
			this.events.add(event.getPayload());
		}
	}

	public <T> List<T> ofType(Class<T> type) {
		return this.events.stream().filter(type::isInstance).map(type::cast).toList();
	}

	public void clear() {
		this.events.clear();
	}

}
