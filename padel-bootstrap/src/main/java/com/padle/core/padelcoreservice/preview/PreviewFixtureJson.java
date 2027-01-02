package com.padle.core.padelcoreservice.preview;

import com.padle.core.application.preview.FixtureCodec;
import tools.jackson.databind.ObjectMapper;

record PreviewFixtureJson<T>(ObjectMapper mapper, Class<T> type) implements FixtureCodec<T> {
    public T read(String stored) { return mapper.readValue(stored, type); }
    public String write(T fixtures) { return mapper.writeValueAsString(fixtures); }
}
