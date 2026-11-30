package com.padle.core.application.conduct.points;

import java.util.List;

public record PointsTotal(long total, List<Stage> stages) {
    public static final PointsTotal EMPTY = new PointsTotal(0, List.of());

    public record Stage(int roundNumber, long points) {}
}
