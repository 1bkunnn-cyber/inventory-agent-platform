CREATE OR REPLACE VIEW ai_run_audit AS
SELECT id AS run_id,actor_id,manager_scope,conversation_id,state,version,created_ms,touched_ms,
       JSON_UNQUOTE(JSON_EXTRACT(snapshot,'$.parentRunId')) AS parent_run_id,
       COALESCE(JSON_EXTRACT(snapshot,'$.attempt'),1) AS attempt_no,
       JSON_EXTRACT(snapshot,'$.attempts') AS prior_attempts,
       JSON_EXTRACT(snapshot,'$.steps') AS current_steps,
       JSON_EXTRACT(snapshot,'$.tokens') AS current_tokens
FROM ai_runs;
