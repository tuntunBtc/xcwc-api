ALTER TABLE bird_binding ADD COLUMN diary_character_id VARCHAR(32) NULL;

-- Prefer the existing private notebook over a subsequently edited catalog mapping.
-- Role-only history has pet_id='' and is never assigned to a physical adoption.
UPDATE bird_binding SET diary_character_id=COALESCE(
    (SELECT e.character_id FROM character_diary_entry e
     WHERE e.user_id=bird_binding.user_id AND e.pet_id=bird_binding.id
     ORDER BY e.sequence_no LIMIT 1),
    (SELECT a.character_id FROM character_diary_analysis a
     WHERE a.user_id=bird_binding.user_id AND a.pet_id=bird_binding.id
     ORDER BY a.source_date,a.id LIMIT 1),
    (SELECT c.character_id FROM character_diary_companion c
     WHERE c.user_id=bird_binding.user_id AND c.pet_id=bird_binding.id
     ORDER BY c.next_due_at,c.character_id LIMIT 1),
    (SELECT m.character_id FROM content_entity m WHERE m.bird_id=bird_binding.bird_id AND m.character_id REGEXP '^[0-9a-f]{32}$')
);

CREATE INDEX ix_binding_diary_role ON bird_binding(user_id,diary_character_id);
