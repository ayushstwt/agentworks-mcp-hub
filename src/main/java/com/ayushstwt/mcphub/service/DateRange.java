package com.ayushstwt.mcphub.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import com.ayushstwt.mcphub.exception.AppException;

/** UTC days, of which the first and the last are included. */
record DateRange(LocalDate from, LocalDate to) {

	private static final int MIN_YEAR = 1970;

	private static final int MAX_YEAR = 9999;

	/** Fails with E005 if a date is missing or the range is reversed or too long. */
	static DateRange checked(LocalDate from, LocalDate to, int maxDays) {
		checkDate("from", from, "to");
		checkDate("to", to, "from");
		if (from.isAfter(to)) {
			throw AppException.invalidField("from", "must not be after to");
		}
		if (ChronoUnit.DAYS.between(from, to) >= maxDays) {
			throw AppException.invalidField("from",
					"must be at most " + maxDays + " days before the end of the range, both days included");
		}
		return new DateRange(from, to);
	}

	Instant start() {
		return from.atStartOfDay().toInstant(ZoneOffset.UTC);
	}

	/** The first moment after the range. */
	Instant end() {
		return to.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
	}

	private static void checkDate(String field, LocalDate date, String other) {
		if (date == null) {
			throw AppException.invalidField(field, "is required if " + other + " is given");
		}
		if (date.getYear() < MIN_YEAR || date.getYear() > MAX_YEAR) {
			throw AppException.invalidField(field, "must be in the years " + MIN_YEAR + " to " + MAX_YEAR);
		}
	}

}
