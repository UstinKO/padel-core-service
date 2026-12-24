package com.padle.core.application.preview;

public interface FixtureCodec<T> {
    T read(String stored);
    String write(T fixtures);
}
