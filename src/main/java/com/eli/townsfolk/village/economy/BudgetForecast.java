package com.eli.townsfolk.village.economy;

/**
 * An estimate of future cash flow, in hundredths of an emerald. The current, incomplete day is
 * excluded. A new town without historical payments uses its planned daily payroll. A negative
 * runway denotes a balanced budget or surplus.
 */
public record BudgetForecast(long weeklyNet, long monthlyNet, int runwayDays, int observedDays) {
    /** Round once per horizon. Runway follows the weekly trend and uses only uncommitted funds. */
    public static BudgetForecast fromDailyRates(
            long available, double recentRate, double longerRate, int days) {
        long weekly = Math.round(recentRate * 7.0);
        long monthly = Math.round(longerRate * 30.0);
        int runway =
                weekly >= 0
                        ? -1
                        : Math.clamp(Math.max(0, available) * 7 / -weekly, 0, Integer.MAX_VALUE);
        return new BudgetForecast(weekly, monthly, runway, days);
    }
}
