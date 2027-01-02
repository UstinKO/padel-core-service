package com.padle.core.application.vouchers;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.padle.core.application.vouchers.VoucherAwards.*;

public interface VoucherStore {
    String language(long player);
    List<Entry> list(long tournament);
    List<Audit> history(long tournament);
    Optional<byte[]> png(long tournament, UUID code);
    void insert(Document document, byte[] png, Optional<LocalDate> reminder);
    void record(UUID code, long actor, Change change);

    interface Codec {
        String write(Document document);
        Document read(String json);
    }
    interface Renderer {
        String terms(String language);
        String instructions(String language, boolean threeMonths);
        byte[] render(Document document);
    }

    interface Templates {
        boolean enabled(long owner);
    }
}
