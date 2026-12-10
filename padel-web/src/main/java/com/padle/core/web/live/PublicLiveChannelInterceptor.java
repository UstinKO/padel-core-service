package com.padle.core.web.live;

import org.springframework.dao.DataAccessException;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

@Component
public class PublicLiveChannelInterceptor implements ChannelInterceptor {
    private final PublicLiveReadAccess access;

    public PublicLiveChannelInterceptor(PublicLiveReadAccess access) {
        this.access = access;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        var headers = StompHeaderAccessor.wrap(message);
        var destination = headers.getDestination();
        if (destination == null) {
            return message;
        }
        var command = headers.getCommand();
        if (command == StompCommand.SUBSCRIBE
                && (destination.contains("*") || destination.contains("?") || destination.contains("{"))) {
            throw new AccessDeniedException("Для публичной подписки требуется точный адрес");
        }
        if (!destination.startsWith(PublicLiveTopic.PREFIX)) {
            return message;
        }
        if (command == StompCommand.SEND) {
            throw new AccessDeniedException("Публичный live доступен только для чтения");
        }
        if (command == StompCommand.SUBSCRIBE) {
            try {
                access.readable(Long.parseLong(destination.substring(PublicLiveTopic.PREFIX.length())));
            } catch (NumberFormatException | PublicLiveException | DataAccessException exception) {
                throw new AccessDeniedException("Публичный live недоступен");
            }
        }
        return message;
    }
}
