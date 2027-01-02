package com.padle.core.application.admin;

import java.util.Optional;

public interface AdminOwners {
    Optional<Long> findIdByEmail(String email);

    long getTotalActiveOwners();
}
