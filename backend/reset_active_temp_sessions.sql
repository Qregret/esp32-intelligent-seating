-- Reset currently active temporary-user sessions to current Beijing time.
-- Use this after deploying the new timezone-fixed backend
-- when the page still shows 8-hour-shifted running durations.

START TRANSACTION;

SET @temp_user_id := (
    SELECT id
    FROM iot_users
    WHERE user_code = 'V0001'
    ORDER BY id
    LIMIT 1
);

UPDATE iot_seats
SET current_session_started_at = NOW(),
    updated_at = NOW()
WHERE power_status = 'on'
  AND current_user_id = @temp_user_id;

UPDATE iot_seat_sessions
SET started_at = NOW(),
    duration_seconds = 0,
    billing_hours = 0,
    charge_amount = 0.00,
    updated_at = NOW()
WHERE session_status = 'active'
  AND user_id = @temp_user_id;

COMMIT;
