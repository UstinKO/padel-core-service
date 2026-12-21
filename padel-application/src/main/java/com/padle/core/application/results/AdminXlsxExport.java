package com.padle.core.application.results;

import java.io.IOException;
import java.io.OutputStream;

public interface AdminXlsxExport {

    void write(String timestamp, OutputStream output) throws IOException;
}
