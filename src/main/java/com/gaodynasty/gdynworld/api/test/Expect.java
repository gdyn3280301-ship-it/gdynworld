package com.gaodynasty.gdynworld.api.test;

import com.gaodynasty.gdynworld.api.script.CoFailed;

import java.util.Locale;

/** {@link TestSite#expect} 量到的一个数。不符合就记下「实际值、要求」并停掉这条测试。 */
public final class Expect {
    private final TestSite site;
    private final String name;
    private final double value;

    Expect(TestSite site, String name, double value) {
        this.site = site;
        this.name = name;
        this.value = value;
    }

    public void above(double min) {
        check(value > min, "> " + number(min));
    }

    public void below(double max) {
        check(value < max, "< " + number(max));
    }

    public void near(double wanted, double tolerance) {
        check(Math.abs(value - wanted) <= tolerance, number(wanted) + " ± " + number(tolerance));
    }

    public void between(double min, double max) {
        check(value >= min && value <= max, number(min) + " ~ " + number(max));
    }

    public void is(double wanted) {
        check(value == wanted, "= " + number(wanted));
    }

    private void check(boolean ok, String wanted) {
        site.checked(name, number(value), wanted, ok);
        if (!ok) throw new CoFailed(name + " = " + number(value) + ", expected " + wanted);
    }

    static String number(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e9) return Long.toString((long) v);
        return String.format(Locale.ROOT, "%.4g", v);
    }
}
