package com.rekordo.model.core.admin;

import java.time.LocalDate;

/**
 * One week of the statistics. The last one of a list is still running.
 *
 * @param start        its Monday, in German time
 * @param newUsers     accounts made in it
 * @param copies       copies added in it, by the clock of the device they were added on
 * @param contributors how many accounts those copies belong to
 */
public record AdminWeekDto(LocalDate start, long newUsers, long copies, long contributors) {}
