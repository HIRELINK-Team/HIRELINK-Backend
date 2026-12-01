package com.hirelink.domain.recommendation.service;

import java.time.LocalTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WageScoreCalculatorTest {

	private final WageScoreCalculator calculator = new WageScoreCalculator();
	private final List<RecommendationTimeRange> fortyHours = List.of(
			time("MON"), time("TUE"), time("WED"), time("THU"), time("FRI"));

	@Test
	void appliesHourlyWageScoreBoundariesAndLinearInterpolation() {
		assertThat(calculator.calculate("HOURLY", 1, fortyHours)).isEqualByComparingTo("50.0");
		assertThat(calculator.calculate("HOURLY", 10_320, fortyHours)).isEqualByComparingTo("50.0");
		assertThat(calculator.calculate("HOURLY", 12_900, fortyHours)).isEqualByComparingTo("75.0");
		assertThat(calculator.calculate("HOURLY", 15_480, fortyHours)).isEqualByComparingTo("100.0");
		assertThat(calculator.calculate("HOURLY", 20_000, fortyHours)).isEqualByComparingTo("100.0");
	}

	@Test
	void scoresMonthlyWageWithTheExistingHourlyConversion() {
		assertThat(calculator.calculate("MONTHLY", 1_793_616, fortyHours))
				.isEqualByComparingTo("50.0");
		assertThat(calculator.calculate("MONTHLY", 2_690_424, fortyHours))
				.isEqualByComparingTo("100.0");
	}

	@Test
	void exposesUnroundedConversionWithoutChangingRecommendationScorePrecision() {
		var sixteenHours = List.of(time("MON"), time("TUE"));
		assertThat(calculator.hourlyWage("MONTHLY", 869, sixteenHours)).isEqualByComparingTo("12.5000000000");
		assertThat(calculator.hourlyWage("HOURLY", 12000, List.of())).isEqualByComparingTo("12000");
		assertThatThrownBy(() -> calculator.hourlyWage("MONTHLY", 1000000, List.of()))
				.isInstanceOf(IllegalArgumentException.class);
	}

	private RecommendationTimeRange time(String day) {
		return new RecommendationTimeRange(day, LocalTime.of(9, 0), LocalTime.of(17, 0));
	}
}
