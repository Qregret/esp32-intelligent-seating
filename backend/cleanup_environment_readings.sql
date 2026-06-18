START TRANSACTION;

DELETE target
FROM iot_environment_readings AS target
JOIN iot_environment_readings AS latest
  ON target.sensor_device_id = latest.sensor_device_id
 AND target.id < latest.id;

COMMIT;
