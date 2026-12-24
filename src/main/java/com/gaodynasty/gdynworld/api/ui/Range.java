package com.gaodynasty.gdynworld.api.ui;

/** 一段区间，{@code low <= high}。 */
public record Range(double low, double high) {
    public Range {
        if (low > high) {
            double t = low;
            low = high;
            high = t;
        }
    }
}
