-- SmartLab seat state repair script
-- Purpose:
-- 1. Normalize temporary visitor data.
-- 2. Fix inconsistent seat rows where power_status and seat_status are out of sync.
-- 3. Ensure "power on but no logged-in user" is shown as "临时使用者".

START TRANSACTION;

UPDATE iot_users
SET full_name = '临时使用者',
    identity_status = 'visitor',
    remark = 'system temporary user',
    updated_at = NOW()
WHERE user_code = 'V0001';

INSERT INTO iot_users (
    user_code,
    full_name,
    rfid_uid,
    face_template_id,
    phone_no,
    identity_status,
    remark,
    created_at,
    updated_at
)
SELECT
    'V0001',
    '临时使用者',
    NULL,
    NULL,
    NULL,
    'visitor',
    'system temporary user',
    NOW(),
    NOW()
WHERE NOT EXISTS (
    SELECT 1
    FROM iot_users
    WHERE user_code = 'V0001'
);

SET @temp_user_id := (
    SELECT id
    FROM iot_users
    WHERE user_code = 'V0001'
    ORDER BY id
    LIMIT 1
);

UPDATE iot_seats
SET seat_status = 'idle',
    power_status = 'off',
    current_user_id = NULL,
    current_session_started_at = NULL,
    updated_at = NOW()
WHERE power_status = 'off';

UPDATE iot_seats
SET seat_status = 'occupied',
    current_user_id = COALESCE(current_user_id, @temp_user_id),
    current_session_started_at = COALESCE(current_session_started_at, NOW()),
    updated_at = NOW()
WHERE power_status = 'on';

UPDATE iot_seat_sessions s
JOIN iot_seats seat ON seat.id = s.seat_id
SET s.session_status = 'finished',
    s.ended_at = COALESCE(s.ended_at, NOW()),
    s.updated_at = NOW()
WHERE s.session_status = 'active'
  AND seat.power_status = 'off';

COMMIT;
