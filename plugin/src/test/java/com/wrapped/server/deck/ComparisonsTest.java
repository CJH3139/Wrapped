package com.wrapped.server.deck;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ComparisonsTest {
    @Test
    void underADayUsesHoursWithOneDecimal() {
        assertEquals("that's 1.5 hours", Comparisons.hours(90));
    }

    @Test
    void underAYearUsesWholeDays() {
        assertEquals("that's 2 days nonstop", Comparisons.hours(3000));
    }

    @Test
    void yearsDropDecimalWhenWhole() {
        assertEquals("that's 3 years nonstop", Comparisons.hours(1_576_800));
    }

    @Test
    void yearsKeepOneDecimalWhenNotWhole() {
        assertEquals("that's 1.5 years nonstop", Comparisons.hours(788_400));
    }
}
