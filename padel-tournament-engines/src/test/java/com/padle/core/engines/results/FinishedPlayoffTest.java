package com.padle.core.engines.results;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import static org.assertj.core.api.Assertions.*;

class FinishedPlayoffTest {
    private final Set<Long> teams = LongStream.rangeClosed(1, 11).boxed().collect(Collectors.toSet());
    private List<FinishedPlayoff.Match> bracket() {
        return List.of(m(1,0,7,5,2,6), m(2,0,11,3,6,4), m(3,0,4,6,5,6),
                m(4,1,1,11,6,4), m(5,1,8,5,6,4), m(6,1,10,6,6,3), m(7,1,2,9,6,3),
                m(8,2,1,2,6,2), m(9,2,8,10,6,3), m(10,3,1,8,6,3));
    }
    @Test void acceptsElevenTeamsWithFiveByesAndActualExcelFinal() {
        assertThat(FinishedPlayoff.validate(bracket(), teams)).isEqualTo(new FinishedPlayoff.Places(1,8));
    }
    @Test void doesNotAdvanceALoser() {
        var rows = new ArrayList<>(bracket()); rows.set(3,m(4,1,1,3,6,4));
        assertThatThrownBy(() -> FinishedPlayoff.validate(rows, teams)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void rejectsRepeatedTeamWithinStage() {
        var rows = new ArrayList<>(bracket()); rows.set(4,m(5,1,1,5,6,4));
        assertThatThrownBy(() -> FinishedPlayoff.validate(rows, teams)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void rejectsForeignTeamsMissingFinalAndDuplicateMatches() {
        assertThatThrownBy(() -> FinishedPlayoff.validate(bracket(), Set.of(1L,8L))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FinishedPlayoff.validate(bracket().subList(0,9), teams)).isInstanceOf(IllegalArgumentException.class);
        var rows = new ArrayList<>(bracket()); rows.add(rows.get(0));
        assertThatThrownBy(() -> FinishedPlayoff.validate(rows, teams)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void rejectsDrawAndInvalidScores() {
        var rows = new ArrayList<>(bracket()); rows.set(9,m(10,3,1,8,6,6));
        assertThatThrownBy(() -> FinishedPlayoff.validate(rows, teams)).isInstanceOf(IllegalArgumentException.class);
        rows.set(9,m(10,3,1,8,8,0));
        assertThatThrownBy(() -> FinishedPlayoff.validate(rows, teams)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void permitsHistoricalRematchesAndTwoTeamFinal() {
        assertThat(FinishedPlayoff.validate(List.of(m(1,3,1,8,3,6)),teams).champion()).isEqualTo(8);
    }
    private FinishedPlayoff.Match m(long id,int stage,long a,long b,int x,int y) {
        return new FinishedPlayoff.Match(id,stage,a,b,x,y);
    }
}
