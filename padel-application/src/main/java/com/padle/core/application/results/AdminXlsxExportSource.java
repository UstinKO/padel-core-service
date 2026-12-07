package com.padle.core.application.results;

import java.util.List;

public interface AdminXlsxExportSource {

    SheetRows read(Dataset dataset);

    enum Dataset {
        CLUBS,
        ADMINISTRATORS,
        PLAYERS,
        TOURNAMENTS,
        REGISTRATIONS,
        PAYMENTS,
        RANKING,
        PASSWORD_RESET_TOKENS,
        KING_OF_COURT_TOURNAMENTS,
        KING_OF_COURT_ROUNDS,
        KING_OF_COURT_COURTS,
        KING_OF_COURT_COURT_PLAYERS,
        KING_OF_COURT_COURT_TEAMS,
        KING_OF_COURT_RESULTS,
        KING_OF_COURT_STATS,
        AMERICANO_ROUNDS,
        AMERICANO_PLAYERS,
        AMERICANO_MATCHES,
        AMERICANO_TEAMS
    }

    /** Значения строки следуют в том же порядке, что и имена столбцов. */
    record SheetRows(List<String> columns, List<List<CellValue>> rows) {
        public SheetRows {
            columns = List.copyOf(columns);
            rows = rows.stream().map(List::copyOf).toList();
        }
    }

    sealed interface CellValue permits EmptyValue, NumberValue, BooleanValue, TextValue, DateValue {}

    enum EmptyValue implements CellValue { INSTANCE }

    record NumberValue(double value) implements CellValue {}

    record BooleanValue(boolean value) implements CellValue {}

    record TextValue(String value) implements CellValue {}

    record DateValue(String value) implements CellValue {}

    final class ReadFailure extends RuntimeException {
        public ReadFailure(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
