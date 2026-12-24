package de.semiclaim;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/** Calculates weekly truce and raid windows using a configured IANA time zone. */
public final class RaidSchedule {

  private final ZoneId zone;
  private final LocalTime weekdayStart;
  private final LocalTime weekdayEnd;
  private final LocalTime weekendStart;
  private final LocalTime weekendEnd;
  private final boolean wholeSeconds;
  private volatile ActiveSecond activeSecond;
  private volatile Transition nextStart;
  private volatile Transition currentEnd;

  private record ActiveSecond(long second, boolean active) {}

  private record Transition(long second, Instant instant) {}

  /** Creates a weekly schedule in the supplied time zone. */
  public RaidSchedule(String zone, String weekdayStart, String weekdayEnd,
      String weekendStart, String weekendEnd) {
    this.zone = ZoneId.of(zone);
    this.weekdayStart = LocalTime.parse(weekdayStart);
    this.weekdayEnd = LocalTime.parse(weekdayEnd);
    this.weekendStart = LocalTime.parse(weekendStart);
    this.weekendEnd = LocalTime.parse(weekendEnd);
    wholeSeconds = this.weekdayStart.getNano() == 0 && this.weekdayEnd.getNano() == 0
        && this.weekendStart.getNano() == 0 && this.weekendEnd.getNano() == 0;
  }

  public ZoneId getZone() {
    return zone;
  }

  /** Returns whether the given instant falls inside a configured raid window. */
  public boolean isRaidActive(Instant instant) {
    ActiveSecond cached = activeSecond;
    if (cached != null && cached.second() == instant.getEpochSecond()) {
      return cached.active();
    }
    ZonedDateTime local = instant.atZone(zone);
    LocalTime start = isWeekdayWindow(local.getDayOfWeek()) ? weekdayStart : weekendStart;
    LocalTime end = isWeekdayWindow(local.getDayOfWeek()) ? weekdayEnd : weekendEnd;
    LocalTime time = local.toLocalTime();
    boolean active = !time.isBefore(start) && time.isBefore(end);
    if (wholeSeconds) {
      activeSecond = new ActiveSecond(instant.getEpochSecond(), active);
    }
    return active;
  }

  /** Finds the next raid start after the given instant. */
  public Instant nextRaidStart(Instant instant) {
    Transition cached = nextStart;
    if (cached != null && cached.second() == instant.getEpochSecond()) {
      return cached.instant();
    }
    ZonedDateTime localNow = instant.atZone(zone);
    LocalDate date = localNow.toLocalDate();
    for (int offset = 0; offset <= 7; offset++) {
      LocalDate candidateDate = date.plusDays(offset);
      boolean weekday = isWeekdayWindow(candidateDate.getDayOfWeek());
      LocalTime start = weekday ? weekdayStart : weekendStart;
      ZonedDateTime candidate = candidateDate.atTime(start).atZone(zone);
      Instant next = candidate.toInstant();
      if (next.isAfter(instant)) {
        if (wholeSeconds) {
          nextStart = new Transition(instant.getEpochSecond(), next);
        }
        return next;
      }
    }
    throw new IllegalStateException("Could not find the next raid window");
  }

  /** Finds the end of the active raid window containing the given instant. */
  public Instant currentRaidEnd(Instant instant) {
    Transition cached = currentEnd;
    if (cached != null && cached.second() == instant.getEpochSecond()) {
      return cached.instant();
    }
    ZonedDateTime local = instant.atZone(zone);
    LocalTime end = isWeekdayWindow(local.getDayOfWeek()) ? weekdayEnd : weekendEnd;
    Instant result = local.toLocalDate().atTime(end).atZone(zone).toInstant();
    currentEnd = new Transition(instant.getEpochSecond(), result);
    return result;
  }

  /** Returns whole seconds until the next raid window. */
  public long secondsUntilRaid(Instant instant) {
    return Math.max(0, Duration.between(instant, nextRaidStart(instant)).toSeconds());
  }

  private boolean isWeekdayWindow(DayOfWeek day) {
    return switch (day) {
      case MONDAY, TUESDAY, WEDNESDAY, THURSDAY -> true;
      default -> false;
    };
  }
}
