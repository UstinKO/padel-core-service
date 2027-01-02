package com.padle.core.application.registration;

import com.padle.core.application.registration.CancellationHistory.ActorKind;
import com.padle.core.application.registration.CancellationHistory.Scope;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CancellationContextTest {
    @Test
    void organizerCommentIsPlainTextAndCannotCarryMarkupOrUnboundedText() {
        var context=CancellationContext.organizer(ActorKind.OWNER, 7L,Scope.PAIR,"  Перенос мероприятия  ");
        assertThat(context.initiator()).isEqualTo(ActorKind.OWNER);
        assertThat(context.actorId()).isEqualTo(7);
        assertThat(context.organizerComment()).isEqualTo("Перенос мероприятия");
        for(var invalid:new String[]{"<script>alert(1)</script>","a".repeat(256),"text"+(char)0}) {
            assertThatThrownBy(()->CancellationContext.organizer(ActorKind.OWNER, 7L,Scope.PAIR,invalid)).isInstanceOf(IllegalArgumentException.class);
        }
    }
}
