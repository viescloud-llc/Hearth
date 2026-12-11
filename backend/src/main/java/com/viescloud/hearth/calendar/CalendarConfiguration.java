package com.viescloud.hearth.calendar;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Switches on the scheduled refresh and background copying used by {@link CalendarSync}. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableAsync
class CalendarConfiguration {

}
