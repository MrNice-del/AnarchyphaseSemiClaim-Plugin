package de.semiclaim;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class RaidScheduleTest {

  private final RaidSchedule schedule = new RaidSchedule(
      "Europe/Berlin", "20:00", "20:30", "19:00", "21:00");

  @Test
  void usesWeekdayAndWeekendRaidWindowsInBerlinTime() {
    assertTrue(schedule.isRaidActive(Instant.parse("2026-11-23T19:15:00Z")));
    assertFalse(schedule.isRaidActive(Instant.parse("2026-11-23T19:30:00Z")));
    assertTrue(schedule.isRaidActive(Instant.parse("2026-11-20T19:30:00Z")));
    assertFalse(schedule.isRaidActive(Instant.parse("2026-11-20T20:01:00Z")));
  }

  @Test
  void cachesTransitionsWithoutRoundingTheCountdownOrMaskingPhaseChanges() {
    Instant start = Instant.parse("2026-11-23T19:00:00Z");
    final Instant end = start.plusSeconds(1800);
    assertEquals(1, schedule.secondsUntilRaid(start.minusSeconds(1)));
    assertEquals(0, schedule.secondsUntilRaid(start.minusNanos(1)));
    assertFalse(schedule.isRaidActive(start.minusNanos(1)));
    assertTrue(schedule.isRaidActive(start));
    assertEquals(end, schedule.currentRaidEnd(start));
    assertEquals(end, schedule.currentRaidEnd(start.plusMillis(950)));
    assertTrue(schedule.isRaidActive(end.minusNanos(1)));
    assertFalse(schedule.isRaidActive(end));
    assertEquals(start.plusSeconds(86400), schedule.nextRaidStart(start));
  }

  @Test
  void fractionalWindowsCanSwitchWithinOneSecond() {
    RaidSchedule shortRaid = new RaidSchedule("UTC", "12:00:00.1", "12:00:00.9",
        "12:00:00.1", "12:00:00.9");
    Instant noon = Instant.parse("2026-11-23T12:00:00Z");
    assertFalse(shortRaid.isRaidActive(noon));
    assertEquals(noon.plusMillis(100), shortRaid.nextRaidStart(noon));
    assertTrue(shortRaid.isRaidActive(noon.plusMillis(500)));
    assertFalse(shortRaid.isRaidActive(noon.plusMillis(950)));
    assertEquals(noon.plusSeconds(86400).plusMillis(100),
        shortRaid.nextRaidStart(noon.plusMillis(500)));
  }

  @Test
  void followsDaylightSavingTimeForTheConfiguredZone() {
    assertTrue(schedule.isRaidActive(Instant.parse("2027-07-05T18:15:00Z")));
    assertFalse(schedule.isRaidActive(Instant.parse("2027-07-05T19:30:00Z")));
  }
}
