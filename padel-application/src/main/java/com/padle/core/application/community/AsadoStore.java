package com.padle.core.application.community;

import com.padle.core.application.community.AsadoModels.Action;
import com.padle.core.application.community.AsadoModels.Signup;
import java.util.List;
import java.util.Optional;

public interface AsadoStore {
    void lockPlayer(long playerId);
    Optional<Signup> find(long tournamentId, long playerId);
    List<Signup> list(long tournamentId);
    Signup save(Signup signup, Action action, long actorId, boolean organizer);
}
