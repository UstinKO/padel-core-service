package com.padle.core.application.admin;

import java.io.IOException;

public interface RatingHistoryExport {
    byte[] exportHistoricalInputs() throws IOException;
}
