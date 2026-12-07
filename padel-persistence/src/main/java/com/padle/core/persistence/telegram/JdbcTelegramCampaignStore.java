package com.padle.core.persistence.telegram;

import com.padle.core.application.telegram.TelegramCampaignStore;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@RequiredArgsConstructor
public class JdbcTelegramCampaignStore implements TelegramCampaignStore {
    private static final int HISTORY_PAGE_SIZE = 20;
    private final JdbcTemplate jdbc;

    @Override
    public Optional<Header> find(UUID id) {
        return jdbc.query("SELECT * FROM telegram_campaigns WHERE id=?", this::header, id).stream().findFirst();
    }

    @Override
    public Optional<Header> lock(UUID id) {
        return jdbc.query("SELECT * FROM telegram_campaigns WHERE id=? FOR UPDATE", this::header, id)
                .stream().findFirst();
    }

    @Override
    public Optional<Header> byRequest(long ownerId, UUID requestId) {
        return jdbc.query("SELECT * FROM telegram_campaigns WHERE owner_id=? AND request_id=?",
                this::header, ownerId, requestId)
                .stream().findFirst();
    }

    private Header header(ResultSet rs, int index) throws SQLException {
        return new Header(rs.getObject("id", UUID.class), rs.getLong("owner_id"), rs.getObject("tournament_id", Long.class),
                rs.getString("author"), rs.getString("message_text"), rs.getString("kind"), rs.getString("state"),
                rs.getString("fingerprint"), rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("expires_at", OffsetDateTime.class),
                new TextVersions(rs.getString("text_es"), rs.getString("text_ru"), rs.getString("text_en")));
    }

    @Override
    public Creation create(NewCampaign campaign) {
        UUID id = UUID.randomUUID();
        var texts = campaign.texts();
        int inserted = jdbc.update("""
                INSERT INTO telegram_campaigns(
                    id,owner_id,author,tournament_id,request_id,fingerprint,message_text,kind,state,source_id,text_es,text_ru,text_en
                ) VALUES(?,?,?,?,?,?,?,?, 'DRAFT', ?,?,?,?) ON CONFLICT(owner_id,request_id) DO NOTHING
                """, id, campaign.ownerId(), campaign.author(), campaign.tournamentId(), campaign.requestId(),
                campaign.fingerprint(), campaign.text(), campaign.kind(), campaign.sourceId(),
                texts.es(), texts.ru(), texts.en());
        return new Creation(byRequest(campaign.ownerId(), campaign.requestId()).orElseThrow(), inserted == 1);
    }

    @Override
    public void add(UUID id, NewRecipient recipient) {
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO telegram_campaign_recipients(campaign_id,player_id,player_name,category,groups_text,
                      chat_id,connection_at,state,reason,message_locale,message_text)
                    VALUES(?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT DO NOTHING
                    """);
            statement.setObject(1, id);
            statement.setLong(2, recipient.playerId());
            statement.setString(3, recipient.name());
            statement.setString(4, recipient.category());
            statement.setString(5, recipient.groups());
            var link = recipient.link();
            if (link != null) {
                statement.setLong(6, link.chatId());
                statement.setObject(7, link.connectedAt());
            } else {
                statement.setNull(6, Types.BIGINT);
                statement.setNull(7, Types.TIMESTAMP_WITH_TIMEZONE);
            }
            statement.setString(8, recipient.state());
            statement.setString(9, recipient.reason());
            statement.setString(10, recipient.language());
            statement.setString(11, recipient.text());
            return statement;
        });
    }

    @Override
    public Optional<Link> connection(long playerId) {
        return jdbc.query("SELECT player_id,chat_id,linked_at FROM player_telegram_connections WHERE player_id=? AND enabled",
                (rs, row) -> new Link(rs.getLong(1), rs.getLong(2), rs.getObject(3, OffsetDateTime.class)), playerId)
                .stream().findFirst();
    }

    @Override
    public List<StoredRecipient> rows(UUID id) {
        return jdbc.query("""
                SELECT r.*, CASE WHEN r.state='IN_FLIGHT' AND r.updated_at<CURRENT_TIMESTAMP-INTERVAL '2 minutes'
                  THEN COALESCE((SELECT CASE WHEN d.state='IN_FLIGHT' THEN 'UNKNOWN' ELSE d.state END
                    FROM player_telegram_deliveries d WHERE d.dedupe_key='campaign:'||r.campaign_id||':'||r.player_id||':'||r.attempt),
                    'UNKNOWN') ELSE r.state END AS visible_state
                FROM telegram_campaign_recipients r WHERE campaign_id=? ORDER BY player_name,player_id
                """, (rs, row) ->
                new StoredRecipient(rs.getLong("player_id"), rs.getString("player_name"), rs.getString("category"),
                        rs.getString("groups_text"), rs.getObject("chat_id", Long.class), rs.getObject("connection_at", OffsetDateTime.class),
                        rs.getString("visible_state"), rs.getString("reason"), rs.getInt("attempt"),
                        Objects.requireNonNullElse(rs.getString("message_locale"), ""),
                        Objects.requireNonNullElse(rs.getString("message_text"), "")), id);
    }

    @Override
    public List<Header> history(Long tournamentId, int page) {
        int offset = page * HISTORY_PAGE_SIZE;
        String order = "ORDER BY created_at DESC,id LIMIT ? OFFSET ?";
        if (tournamentId == null) {
            return jdbc.query("SELECT * FROM telegram_campaigns " + order, this::header, HISTORY_PAGE_SIZE, offset);
        }
        return jdbc.query("SELECT * FROM telegram_campaigns WHERE tournament_id=? " + order,
                this::header, tournamentId, HISTORY_PAGE_SIZE, offset);
    }

    @Override
    public void queue(UUID id) {
        jdbc.update("UPDATE telegram_campaigns SET state='QUEUED',confirmed_at=CURRENT_TIMESTAMP WHERE id=? AND state='DRAFT'", id);
        finishCampaigns();
    }

    @Override
    public boolean action(UUID id, UUID requestId) {
        return jdbc.update("INSERT INTO telegram_campaign_actions(campaign_id,request_id) VALUES(?,?) ON CONFLICT DO NOTHING",
                id, requestId) == 1;
    }

    @Override
    public void retry(UUID id) {
        jdbc.update("UPDATE telegram_campaign_recipients SET state='PENDING',updated_at=CURRENT_TIMESTAMP WHERE campaign_id=? AND state='FAILED'", id);
        jdbc.update("UPDATE telegram_campaigns SET state='QUEUED' WHERE id=?", id);
    }

    @Override
    public void result(UUID id, long playerId, String state, String reason) {
        jdbc.update("UPDATE telegram_campaign_recipients SET state=?,reason=?,updated_at=CURRENT_TIMESTAMP WHERE campaign_id=? AND player_id=?",
                state, reason, id, playerId);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<Dispatch> claim() {
        return jdbc.query("""
                WITH candidate AS (
                  SELECT r.campaign_id,r.player_id FROM telegram_campaign_recipients r
                  JOIN telegram_campaigns c ON c.id=r.campaign_id
                  WHERE r.state='PENDING' AND c.state='QUEUED' ORDER BY c.created_at,r.player_id
                  FOR UPDATE OF r SKIP LOCKED LIMIT 1
                ) UPDATE telegram_campaign_recipients r SET state='IN_FLIGHT',attempt=attempt+1,updated_at=CURRENT_TIMESTAMP
                  FROM candidate c WHERE r.campaign_id=c.campaign_id AND r.player_id=c.player_id
                  RETURNING r.campaign_id,r.player_id,r.attempt
                """, (rs, row) -> new Dispatch(rs.getObject(1, UUID.class), rs.getLong(2), rs.getInt(3))).stream().findFirst();
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void uncertain(Dispatch dispatch) {
        jdbc.update("""
                UPDATE telegram_campaign_recipients SET state='UNKNOWN',reason='UNCERTAIN',updated_at=CURRENT_TIMESTAMP
                WHERE campaign_id=? AND player_id=? AND state='IN_FLIGHT' AND attempt=?
                """, dispatch.campaignId(), dispatch.playerId(), dispatch.attempt());
    }

    @Override
    @Transactional
    public void recover() {
        jdbc.update("""
                UPDATE telegram_campaign_recipients r SET state=COALESCE((SELECT CASE WHEN d.state='IN_FLIGHT' THEN 'UNKNOWN'
                  ELSE d.state END FROM player_telegram_deliveries d WHERE d.dedupe_key=
                  'campaign:'||r.campaign_id||':'||r.player_id||':'||r.attempt),'UNKNOWN'),reason='RECOVERED'
                WHERE r.state='IN_FLIGHT' AND r.updated_at<CURRENT_TIMESTAMP-INTERVAL '2 minutes'
                """);
        finishCampaigns();
    }

    @Override
    public void finishCampaigns() {
        jdbc.update("""
                UPDATE telegram_campaigns c SET state='FINISHED' WHERE c.state='QUEUED' AND NOT EXISTS
                (SELECT 1 FROM telegram_campaign_recipients r WHERE r.campaign_id=c.id AND r.state IN ('PENDING','IN_FLIGHT'))
                """);
    }
}
