package com.hirelink.domain.recommendation.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import org.springframework.stereotype.Component;

@Component
public class WageScoreCalculator {

	public BigDecimal calculate(String wageType, Integer wageAmount, List<RecommendationTimeRange> requiredWorkTimes) {
		if (!isValidWage(wageType, wageAmount, requiredWorkTimes)) {
			throw new IllegalArgumentException("급여 계산 데이터가 유효하지 않습니다.");
		}
		BigDecimal hourlyWage = hourlyWage(wageType, wageAmount, requiredWorkTimes);
		if (hourlyWage.compareTo(RecommendationPolicyV2.WAGE_SCORE_MINIMUM) <= 0) {
			return RecommendationPolicyV2.MINIMUM_WAGE_SCORE;
		}
		if (hourlyWage.compareTo(RecommendationPolicyV2.WAGE_SCORE_MAXIMUM) >= 0) {
			return RecommendationScoreSupport.HUNDRED;
		}
		BigDecimal wageRange = RecommendationPolicyV2.WAGE_SCORE_MAXIMUM
				.subtract(RecommendationPolicyV2.WAGE_SCORE_MINIMUM);
		BigDecimal scoreRange = RecommendationScoreSupport.HUNDRED
				.subtract(RecommendationPolicyV2.MINIMUM_WAGE_SCORE);
		return hourlyWage.subtract(RecommendationPolicyV2.WAGE_SCORE_MINIMUM)
				.multiply(scoreRange)
				.divide(wageRange, 10, RoundingMode.HALF_UP)
				.add(RecommendationPolicyV2.MINIMUM_WAGE_SCORE);
	}

	static boolean isValidWage(String wageType, Integer wageAmount, List<RecommendationTimeRange> requiredWorkTimes) {
		if (wageAmount == null || wageAmount <= 0 || !("HOURLY".equals(wageType) || "MONTHLY".equals(wageType))) {
			return false;
		}
		return !"MONTHLY".equals(wageType) || WorkTimeNormalizer.allValid(requiredWorkTimes);
	}

	public BigDecimal hourlyWage(String wageType, Integer wageAmount,
			List<RecommendationTimeRange> requiredWorkTimes) {
		if (!isValidWage(wageType, wageAmount, requiredWorkTimes)) {
			throw new IllegalArgumentException("급여 계산 데이터가 유효하지 않습니다.");
		}
		if ("HOURLY".equals(wageType)) {
			return BigDecimal.valueOf(wageAmount);
		}
		long weeklyMinutes = WorkTimeNormalizer.totalMinutes(WorkTimeNormalizer.normalize(requiredWorkTimes));
		BigDecimal monthlyHours = BigDecimal.valueOf(weeklyMinutes)
				.divide(BigDecimal.valueOf(60), 10, RoundingMode.HALF_UP)
				.multiply(RecommendationPolicyV2.WEEKS_PER_MONTH);
		return BigDecimal.valueOf(wageAmount).divide(monthlyHours, 10, RoundingMode.HALF_UP);
	}
}
