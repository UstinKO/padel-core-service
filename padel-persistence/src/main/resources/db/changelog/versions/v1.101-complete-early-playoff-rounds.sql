UPDATE americano_rounds_db r
SET status = 'COMPLETED',
    completed_at = COALESCE(r.completed_at,
        (SELECT MAX(m.completed_at) FROM americano_matches_db m WHERE m.round_id = r.id))
WHERE r.phase = 'PLAYOFF'
  AND r.note = 'CONFIRMED_ROUND_OF_16'
  AND r.status = 'IN_PROGRESS'
  AND EXISTS (SELECT 1 FROM americano_matches_db m WHERE m.round_id = r.id)
  AND NOT EXISTS (SELECT 1 FROM americano_matches_db m
      WHERE m.round_id = r.id AND m.status <> 'COMPLETED');
