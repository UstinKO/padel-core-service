package com.padle.core.persistence.community;

import com.padle.core.application.community.AwardStore;
import com.padle.core.application.community.AwardModels.*;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcAwardStore implements AwardStore {
    private final JdbcTemplate jdbc;
    public JdbcAwardStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    @Override public void lockPlayer(long id) {
        jdbc.queryForObject("SELECT id FROM player_padel_db WHERE id=? FOR UPDATE",Long.class,id);
    }
    @Override public Optional<Candidate> candidate(long id) {
        return jdbc.query("SELECT id, concat(nombre,' ',apellido) name FROM player_padel_db WHERE id=?",
                (rs,n)->new Candidate(rs.getLong("id"),rs.getString("name")),id).stream().findFirst();
    }
    @Override public List<Candidate> search(String query) {
        return jdbc.query("""
                SELECT id, concat(nombre,' ',apellido) name FROM player_padel_db
                WHERE strpos(lower(concat(nombre,' ',apellido)),lower(?))>0
                ORDER BY lower(nombre),lower(apellido),id LIMIT 50
                """,(rs,n)->new Candidate(rs.getLong("id"),rs.getString("name")),query);
    }
    @Override public List<Candidate> guestCandidates(int year,Category category) {
        return jdbc.query("""
                SELECT guest_candidate_key,display_name FROM community_award_guest_candidate
                WHERE award_year=? AND category=? ORDER BY display_name,guest_candidate_key
                """,(rs,n)->new Candidate(null,rs.getString("display_name"),rs.getString("guest_candidate_key")),year,category.name());
    }
    @Override public List<Candidate> suggestions(int year,Category category) {
        return jdbc.query("""
                SELECT p.id,concat(p.nombre,' ',p.apellido) name
                FROM community_award_suggestion s JOIN player_padel_db p ON p.id=s.candidate_id
                WHERE s.award_year=? AND s.category=?
                ORDER BY lower(p.nombre),lower(p.apellido),p.id
                """,(rs,n)->new Candidate(rs.getLong("id"),rs.getString("name")),year,category.name());
    }
    @Override public List<Vote> votes(int year,long id) {
        return jdbc.query("""
                SELECT v.category,v.candidate_id,v.guest_candidate_key,v.version,
                       CASE WHEN v.guest_candidate_key IS NOT NULL THEN g.display_name ELSE concat(p.nombre,' ',p.apellido) END name
                FROM community_award_vote v LEFT JOIN player_padel_db p ON p.id=v.candidate_id
                LEFT JOIN community_award_guest_candidate g ON g.award_year=v.award_year
                     AND g.category=v.category AND g.guest_candidate_key=v.guest_candidate_key
                WHERE v.award_year=? AND v.voter_id=? ORDER BY v.category
                """,(rs,n)->new Vote(Category.valueOf(rs.getString("category")),rs.getObject("candidate_id",Long.class),
                rs.getString("name"),rs.getLong("version"),rs.getString("guest_candidate_key")),year,id);
    }
    @Override
    public List<CandidateCount> counts(int year) {
        return jdbc.query("""
                SELECT v.category, v.candidate_id, v.guest_candidate_key,
                       CASE WHEN v.guest_candidate_key IS NOT NULL THEN g.display_name
                            ELSE concat(p.nombre, ' ', p.apellido) END name,
                       count(*) votes
                FROM community_award_vote v
                LEFT JOIN player_padel_db p ON p.id = v.candidate_id
                LEFT JOIN community_award_guest_candidate g ON g.award_year = v.award_year
                     AND g.category = v.category AND g.guest_candidate_key = v.guest_candidate_key
                WHERE v.award_year = ?
                GROUP BY v.category, v.candidate_id, v.guest_candidate_key, g.display_name, p.nombre, p.apellido
                """, (rs, row) -> new CandidateCount(Category.valueOf(rs.getString("category")),
                new Candidate(rs.getObject("candidate_id", Long.class), rs.getString("name"),
                        rs.getString("guest_candidate_key")), rs.getLong("votes")), year);
    }
    @Override
    public List<VoteDetail> voteDetails(int year, Category category) {
        return jdbc.query("""
                SELECT v.voter_id, concat(voter.nombre, ' ', voter.apellido) voter_name,
                       v.candidate_id, v.guest_candidate_key, v.updated_at,
                       CASE WHEN v.guest_candidate_key IS NOT NULL THEN g.display_name
                            ELSE concat(candidate.nombre, ' ', candidate.apellido) END candidate_name
                FROM community_award_vote v
                LEFT JOIN player_padel_db voter ON voter.id = v.voter_id
                LEFT JOIN player_padel_db candidate ON candidate.id = v.candidate_id
                LEFT JOIN community_award_guest_candidate g ON g.award_year = v.award_year
                     AND g.category = v.category AND g.guest_candidate_key = v.guest_candidate_key
                WHERE v.award_year = ? AND v.category = ?
                ORDER BY lower(concat(voter.nombre, ' ', voter.apellido)), v.voter_id
                """, (rs, row) -> new VoteDetail(rs.getLong("voter_id"), rs.getString("voter_name"),
                new Candidate(rs.getObject("candidate_id", Long.class), rs.getString("candidate_name"),
                        rs.getString("guest_candidate_key")), rs.getTimestamp("updated_at").toInstant()),
                year, category.name());
    }
    @Override public Vote save(int year,long voter,Category c,long target,long version) {
        jdbc.update("""
                INSERT INTO community_award_vote(award_year,voter_id,category,candidate_id,version)
                VALUES (?,?,?,?,?) ON CONFLICT(award_year,voter_id,category)
                DO UPDATE SET candidate_id=EXCLUDED.candidate_id,guest_candidate_key=NULL,version=EXCLUDED.version,updated_at=now()
                """,year,voter,c.name(),target,version);
        jdbc.update("""
                INSERT INTO community_award_suggestion(award_year,category,candidate_id)
                VALUES(?,?,?) ON CONFLICT(award_year,category,candidate_id) DO NOTHING
                """,year,c.name(),target);
        return votes(year,voter).stream().filter(v->v.category()==c).findFirst().orElseThrow();
    }
    @Override public Vote saveGuest(int year,long voter,Category c,String guestKey,long version) {
        jdbc.update("""
                INSERT INTO community_award_vote(award_year,voter_id,category,guest_candidate_key,version)
                VALUES (?,?,?,?,?) ON CONFLICT(award_year,voter_id,category)
                DO UPDATE SET candidate_id=NULL,guest_candidate_key=EXCLUDED.guest_candidate_key,
                version=EXCLUDED.version,updated_at=now()
                """,year,voter,c.name(),guestKey,version);
        return votes(year,voter).stream().filter(v->v.category()==c).findFirst().orElseThrow();
    }
    @Override public boolean eligible(int year,long id,boolean candidate) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM community_award_eligibility WHERE award_year=? AND player_id=? AND "
                +(candidate?"candidate":"voter")+"=true)",Boolean.class,year,id));
    }
    @Override public List<Eligibility> eligibility(int year) {
        return jdbc.query("""
                SELECT e.player_id,concat(p.nombre,' ',p.apellido) name,e.voter,e.candidate
                FROM community_award_eligibility e JOIN player_padel_db p ON p.id=e.player_id
                WHERE e.award_year=? ORDER BY name,e.player_id
                """,(rs,n)->new Eligibility(rs.getLong("player_id"),rs.getString("name"),rs.getBoolean("voter"),rs.getBoolean("candidate")),year);
    }
    @Override public void eligibility(int year,long id,boolean voter,boolean candidate,long actor) {
        jdbc.update("""
                INSERT INTO community_award_eligibility(award_year,player_id,voter,candidate,actor_id)
                VALUES(?,?,?,?,?) ON CONFLICT(award_year,player_id) DO UPDATE SET
                voter=EXCLUDED.voter,candidate=EXCLUDED.candidate,actor_id=EXCLUDED.actor_id,updated_at=now()
                """,year,id,voter,candidate,actor);
    }
    @Override public long propose(int year,long id,String text) {
        return jdbc.queryForObject("INSERT INTO community_award_proposal(award_year,player_id,body) VALUES(?,?,?) RETURNING id",Long.class,year,id,text);
    }
    @Override public List<Proposal> proposals(int year) {
        return jdbc.query("""
                SELECT s.id,s.player_id,concat(p.nombre,' ',p.apellido) name,s.body,s.created_at
                FROM community_award_proposal s JOIN player_padel_db p ON p.id=s.player_id
                WHERE s.award_year=? ORDER BY s.id DESC
                """,(rs,n)->new Proposal(rs.getLong("id"),rs.getLong("player_id"),rs.getString("name"),rs.getString("body"),rs.getTimestamp("created_at").toInstant()),year);
    }
}
