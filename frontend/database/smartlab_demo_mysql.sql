-- SmartLab IoT Dashboard demo database
-- Assumption: MySQL 8.x / MariaDB 10.6+
-- Import example:
--   mysql -u root -p < database/smartlab_demo_mysql.sql

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

DROP DATABASE IF EXISTS esp32;
CREATE DATABASE esp32
  CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

USE esp32;

CREATE TABLE iot_devices (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  device_code VARCHAR(50) NOT NULL,
  device_name VARCHAR(100) NOT NULL,
  device_type ENUM('edge_gateway', 'esp32_cam', 'rfid_reader', 'env_sensor', 'relay_controller') NOT NULL,
  serial_no VARCHAR(64) DEFAULT NULL,
  mac_address VARCHAR(32) DEFAULT NULL,
  ip_address VARCHAR(45) DEFAULT NULL,
  firmware_version VARCHAR(32) DEFAULT NULL,
  online_status ENUM('online', 'offline', 'maintenance') NOT NULL DEFAULT 'online',
  location_desc VARCHAR(120) DEFAULT NULL,
  last_seen_at DATETIME DEFAULT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_iot_devices_code (device_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE iot_users (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  user_code VARCHAR(40) NOT NULL,
  full_name VARCHAR(50) NOT NULL,
  rfid_uid VARCHAR(32) DEFAULT NULL,
  face_template_id VARCHAR(64) DEFAULT NULL,
  phone_no VARCHAR(20) DEFAULT NULL,
  identity_status ENUM('active', 'visitor', 'disabled') NOT NULL DEFAULT 'active',
  remark VARCHAR(255) DEFAULT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_iot_users_code (user_code),
  UNIQUE KEY uk_iot_users_rfid (rfid_uid)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE iot_seats (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  seat_code VARCHAR(20) NOT NULL,
  seat_name VARCHAR(20) NOT NULL,
  relay_device_id BIGINT UNSIGNED NOT NULL,
  relay_channel TINYINT UNSIGNED NOT NULL,
  seat_status ENUM('occupied', 'idle', 'fault') NOT NULL DEFAULT 'idle',
  power_status ENUM('on', 'off') NOT NULL DEFAULT 'off',
  current_user_id BIGINT UNSIGNED DEFAULT NULL,
  hourly_rate DECIMAL(10,2) NOT NULL DEFAULT 2.00,
  daily_cap_amount DECIMAL(10,2) NOT NULL DEFAULT 20.00,
  current_session_started_at DATETIME DEFAULT NULL,
  remark VARCHAR(255) DEFAULT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_iot_seats_code (seat_code),
  KEY idx_iot_seats_current_user (current_user_id),
  CONSTRAINT fk_iot_seats_device FOREIGN KEY (relay_device_id) REFERENCES iot_devices (id),
  CONSTRAINT fk_iot_seats_user FOREIGN KEY (current_user_id) REFERENCES iot_users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE iot_seat_sessions (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  seat_id BIGINT UNSIGNED NOT NULL,
  user_id BIGINT UNSIGNED DEFAULT NULL,
  session_source ENUM('rfid_auth', 'manual', 'system_restore') NOT NULL DEFAULT 'rfid_auth',
  started_at DATETIME NOT NULL,
  ended_at DATETIME DEFAULT NULL,
  duration_seconds INT UNSIGNED NOT NULL DEFAULT 0,
  billing_hours INT UNSIGNED NOT NULL DEFAULT 0,
  hourly_rate DECIMAL(10,2) NOT NULL DEFAULT 2.00,
  charge_amount DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  session_status ENUM('active', 'finished', 'cancelled') NOT NULL DEFAULT 'active',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_iot_seat_sessions_seat (seat_id),
  KEY idx_iot_seat_sessions_user (user_id),
  KEY idx_iot_seat_sessions_started_at (started_at),
  CONSTRAINT fk_iot_seat_sessions_seat FOREIGN KEY (seat_id) REFERENCES iot_seats (id),
  CONSTRAINT fk_iot_seat_sessions_user FOREIGN KEY (user_id) REFERENCES iot_users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE iot_relay_actions (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  seat_id BIGINT UNSIGNED NOT NULL,
  relay_device_id BIGINT UNSIGNED NOT NULL,
  relay_channel TINYINT UNSIGNED NOT NULL,
  action ENUM('on', 'off') NOT NULL,
  trigger_source ENUM('auth_success', 'manual', 'system') NOT NULL,
  operator_name VARCHAR(50) DEFAULT NULL,
  action_result ENUM('success', 'failed') NOT NULL DEFAULT 'success',
  action_message VARCHAR(255) DEFAULT NULL,
  executed_at DATETIME NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_iot_relay_actions_seat (seat_id),
  KEY idx_iot_relay_actions_executed_at (executed_at),
  CONSTRAINT fk_iot_relay_actions_seat FOREIGN KEY (seat_id) REFERENCES iot_seats (id),
  CONSTRAINT fk_iot_relay_actions_device FOREIGN KEY (relay_device_id) REFERENCES iot_devices (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE iot_auth_events (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  gateway_device_id BIGINT UNSIGNED NOT NULL,
  camera_device_id BIGINT UNSIGNED DEFAULT NULL,
  rfid_device_id BIGINT UNSIGNED DEFAULT NULL,
  user_id BIGINT UNSIGNED DEFAULT NULL,
  seat_id BIGINT UNSIGNED DEFAULT NULL,
  rfid_uid VARCHAR(32) DEFAULT NULL,
  camera_status VARCHAR(50) DEFAULT NULL,
  flow_state ENUM('idle', 'processing', 'success', 'error') NOT NULL DEFAULT 'idle',
  similarity DECIMAL(5,2) DEFAULT NULL,
  auth_result ENUM('granted', 'denied', 'standby') NOT NULL DEFAULT 'standby',
  status_text VARCHAR(255) NOT NULL,
  snapshot_url VARCHAR(255) DEFAULT NULL,
  created_at DATETIME NOT NULL,
  PRIMARY KEY (id),
  KEY idx_iot_auth_events_created_at (created_at),
  KEY idx_iot_auth_events_user (user_id),
  KEY idx_iot_auth_events_seat (seat_id),
  CONSTRAINT fk_iot_auth_events_gateway FOREIGN KEY (gateway_device_id) REFERENCES iot_devices (id),
  CONSTRAINT fk_iot_auth_events_camera FOREIGN KEY (camera_device_id) REFERENCES iot_devices (id),
  CONSTRAINT fk_iot_auth_events_rfid FOREIGN KEY (rfid_device_id) REFERENCES iot_devices (id),
  CONSTRAINT fk_iot_auth_events_user FOREIGN KEY (user_id) REFERENCES iot_users (id),
  CONSTRAINT fk_iot_auth_events_seat FOREIGN KEY (seat_id) REFERENCES iot_seats (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE iot_environment_readings (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  sensor_device_id BIGINT UNSIGNED NOT NULL,
  temperature_c DECIMAL(5,2) NOT NULL,
  humidity_percent DECIMAL(5,2) NOT NULL,
  temp_gauge TINYINT UNSIGNED NOT NULL,
  humidity_gauge TINYINT UNSIGNED NOT NULL,
  battery_percent TINYINT UNSIGNED DEFAULT NULL,
  recorded_at DATETIME NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_iot_environment_readings_recorded_at (recorded_at),
  KEY idx_iot_environment_readings_device (sensor_device_id),
  CONSTRAINT fk_iot_environment_readings_device FOREIGN KEY (sensor_device_id) REFERENCES iot_devices (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE iot_system_logs (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  device_id BIGINT UNSIGNED DEFAULT NULL,
  seat_id BIGINT UNSIGNED DEFAULT NULL,
  user_id BIGINT UNSIGNED DEFAULT NULL,
  log_type ENUM('MQTT', 'Serial', 'HTTP', 'AI', 'GPIO', 'SYS') NOT NULL,
  log_level ENUM('info', 'warning', 'error') NOT NULL DEFAULT 'info',
  message VARCHAR(255) NOT NULL,
  raw_payload JSON DEFAULT NULL,
  created_at DATETIME NOT NULL,
  PRIMARY KEY (id),
  KEY idx_iot_system_logs_created_at (created_at),
  KEY idx_iot_system_logs_type (log_type),
  CONSTRAINT fk_iot_system_logs_device FOREIGN KEY (device_id) REFERENCES iot_devices (id),
  CONSTRAINT fk_iot_system_logs_seat FOREIGN KEY (seat_id) REFERENCES iot_seats (id),
  CONSTRAINT fk_iot_system_logs_user FOREIGN KEY (user_id) REFERENCES iot_users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO iot_devices
  (id, device_code, device_name, device_type, serial_no, mac_address, ip_address, firmware_version, online_status, location_desc, last_seen_at)
VALUES
  (1, 'EDGE-GW-01', '实验室边缘网关', 'edge_gateway', 'GW20260324001', '34:85:18:AC:20:01', '192.168.10.10', 'v1.4.2', 'online', '实验室主控柜', '2026-03-24 14:47:10'),
  (2, 'ESP32-CAM-01', 'ESP32 摄像头', 'esp32_cam', 'CAM20260324001', '34:85:18:AC:20:02', '192.168.10.21', 'v1.2.8', 'online', '认证终端上方', '2026-03-24 14:47:09'),
  (3, 'RFID-RC522-01', 'RFID 读卡器', 'rfid_reader', 'RFID20260324001', '34:85:18:AC:20:03', '192.168.10.22', 'v1.1.5', 'online', '认证终端前面板', '2026-03-24 14:47:08'),
  (4, 'SHT30-ENV-01', '温湿度传感器', 'env_sensor', 'ENV20260324001', '34:85:18:AC:20:04', '192.168.10.23', 'v1.0.9', 'online', '实验室环境采集点', '2026-03-24 14:47:07'),
  (5, 'RELAY-CTRL-01', '6 路继电器控制板', 'relay_controller', 'RELAY20260324001', '34:85:18:AC:20:05', '192.168.10.24', 'v1.3.1', 'online', '座位电源控制箱', '2026-03-24 14:47:10');

INSERT INTO iot_users
  (id, user_code, full_name, rfid_uid, face_template_id, phone_no, identity_status, remark)
VALUES
  (1, 'U0001', '示例用户01', '00 11 22 01', 'FACE-TPL-0001', '10000000001', 'active', '演示成员'),
  (2, 'U0002', '示例用户02', '00 11 22 02', 'FACE-TPL-0002', '10000000002', 'active', '演示成员'),
  (3, 'U0003', '示例用户03', '00 11 22 03', 'FACE-TPL-0003', '10000000003', 'active', '演示成员'),
  (4, 'U0004', '示例用户04', '00 11 22 04', 'FACE-TPL-0004', '10000000004', 'active', '演示成员'),
  (5, 'U0005', '示例用户05', '00 11 22 05', 'FACE-TPL-0005', '10000000005', 'active', '演示成员'),
  (6, 'U0006', '示例用户06', '00 11 22 06', 'FACE-TPL-0006', '10000000006', 'active', '演示成员'),
  (7, 'V0001', '临时访客', NULL, NULL, NULL, 'visitor', '人工授权访客');

INSERT INTO iot_seats
  (id, seat_code, seat_name, relay_device_id, relay_channel, seat_status, power_status, current_user_id, hourly_rate, daily_cap_amount, current_session_started_at, remark)
VALUES
  (1, 'Seat-01', '座位01', 5, 1, 'occupied', 'on', 7, 2.00, 20.00, '2026-03-24 14:45:52', '当前为临时访客使用'),
  (2, 'Seat-02', '座位02', 5, 2, 'occupied', 'on', 2, 2.00, 20.00, '2026-03-24 14:47:02', '人脸 + RFID 验证成功'),
  (3, 'Seat-03', '座位03', 5, 3, 'occupied', 'on', 3, 2.00, 20.00, '2026-03-24 13:58:19', '正常使用'),
  (4, 'Seat-04', '座位04', 5, 4, 'occupied', 'on', 4, 2.00, 20.00, '2026-03-24 14:46:32', '正常使用'),
  (5, 'Seat-05', '座位05', 5, 5, 'occupied', 'on', 5, 2.00, 20.00, '2026-03-24 12:37:45', '长时段占用'),
  (6, 'Seat-06', '座位06', 5, 6, 'idle', 'off', NULL, 2.00, 20.00, NULL, '当前空闲');

INSERT INTO iot_seat_sessions
  (id, seat_id, user_id, session_source, started_at, ended_at, duration_seconds, billing_hours, hourly_rate, charge_amount, session_status)
VALUES
  (1, 1, 7, 'manual', '2026-03-24 14:45:52', NULL, 78, 1, 2.00, 2.00, 'active'),
  (2, 2, 2, 'rfid_auth', '2026-03-24 14:47:02', NULL, 4, 1, 2.00, 2.00, 'active'),
  (3, 3, 3, 'rfid_auth', '2026-03-24 13:58:19', NULL, 3031, 1, 2.00, 2.00, 'active'),
  (4, 4, 4, 'rfid_auth', '2026-03-24 14:46:32', NULL, 38, 1, 2.00, 2.00, 'active'),
  (5, 5, 5, 'rfid_auth', '2026-03-24 12:37:45', NULL, 7770, 3, 2.00, 6.00, 'active'),
  (6, 6, 6, 'rfid_auth', '2026-03-24 14:20:10', '2026-03-24 14:28:30', 500, 1, 2.00, 2.00, 'finished');

INSERT INTO iot_relay_actions
  (id, seat_id, relay_device_id, relay_channel, action, trigger_source, operator_name, action_result, action_message, executed_at)
VALUES
  (1, 1, 5, 1, 'on', 'manual', '管理员', 'success', '临时访客授权后手动开启', '2026-03-24 14:45:52'),
  (2, 2, 5, 2, 'on', 'auth_success', '系统', 'success', '示例用户02认证通过后开启座位电源', '2026-03-24 14:47:02'),
  (3, 3, 5, 3, 'on', 'auth_success', '系统', 'success', '示例用户03认证通过后开启座位电源', '2026-03-24 13:58:19'),
  (4, 4, 5, 4, 'on', 'auth_success', '系统', 'success', '示例用户04认证通过后开启座位电源', '2026-03-24 14:46:32'),
  (5, 5, 5, 5, 'on', 'auth_success', '系统', 'success', '示例用户05认证通过后开启座位电源', '2026-03-24 12:37:45'),
  (6, 6, 5, 6, 'off', 'system', '系统', 'success', '座位无人使用，保持断电待机', '2026-03-24 14:28:31');

INSERT INTO iot_auth_events
  (id, gateway_device_id, camera_device_id, rfid_device_id, user_id, seat_id, rfid_uid, camera_status, flow_state, similarity, auth_result, status_text, snapshot_url, created_at)
VALUES
  (1, 1, 2, 3, 2, 2, '00 11 22 02', '识别完成', 'success', 98.50, 'granted', '验证通过，正在联动继电器与座位设备…', '/snapshots/20260324/auth_0001.jpg', '2026-03-24 14:47:02'),
  (2, 1, 2, 3, 4, 4, '00 11 22 04', '识别完成', 'success', 96.20, 'granted', '验证通过，正在联动继电器与座位设备…', '/snapshots/20260324/auth_0002.jpg', '2026-03-24 14:46:32'),
  (3, 1, 2, 3, 5, 5, '00 11 22 05', '识别完成', 'success', 95.40, 'granted', '验证通过，正在联动继电器与座位设备…', '/snapshots/20260324/auth_0003.jpg', '2026-03-24 12:37:45'),
  (4, 1, 2, 3, NULL, NULL, 'AA 00 BB 11', '正在识别', 'error', 41.30, 'denied', '人脸比对失败，请重试', '/snapshots/20260324/auth_0004.jpg', '2026-03-24 14:31:18'),
  (5, 1, 2, 3, NULL, NULL, NULL, '监控中', 'idle', 0.00, 'standby', '会话已建立，等待下一次认证请求…', NULL, '2026-03-24 14:47:10');

INSERT INTO iot_environment_readings
  (id, sensor_device_id, temperature_c, humidity_percent, temp_gauge, humidity_gauge, battery_percent, recorded_at)
VALUES
  (1, 4, 25.10, 45.20, 63, 45, 92, '2026-03-24 14:34:00'),
  (2, 4, 25.30, 46.80, 63, 47, 92, '2026-03-24 14:36:00'),
  (3, 4, 25.50, 47.20, 64, 47, 92, '2026-03-24 14:38:00'),
  (4, 4, 25.60, 44.90, 64, 45, 91, '2026-03-24 14:40:00'),
  (5, 4, 25.80, 43.70, 65, 44, 91, '2026-03-24 14:42:00'),
  (6, 4, 25.90, 43.50, 65, 44, 91, '2026-03-24 14:44:00'),
  (7, 4, 26.00, 44.10, 65, 44, 91, '2026-03-24 14:45:00'),
  (8, 4, 25.90, 43.50, 65, 44, 91, '2026-03-24 14:47:00');

INSERT INTO iot_system_logs
  (id, device_id, seat_id, user_id, log_type, log_level, message, raw_payload, created_at)
VALUES
  (1, 4, NULL, NULL, 'MQTT', 'info', '环境数据更新：温度 25.9°C / 湿度 43.5%', JSON_OBJECT('temperature_c', 25.9, 'humidity_percent', 43.5), '2026-03-24 14:47:00'),
  (2, 3, NULL, 2, 'Serial', 'info', 'RFID 卡片 00 11 22 02 刷入', JSON_OBJECT('rfid_uid', '00 11 22 02'), '2026-03-24 14:47:01'),
  (3, 2, NULL, 2, 'HTTP', 'info', '收到边缘摄像头实时画面', JSON_OBJECT('camera_device', 'ESP32-CAM-01'), '2026-03-24 14:47:01'),
  (4, 1, NULL, 2, 'AI', 'info', '模型开始执行人脸特征匹配', JSON_OBJECT('similarity_stage', 'processing'), '2026-03-24 14:47:01'),
  (5, 1, 2, 2, 'AI', 'info', '人脸匹配成功，相似度 98.5%', JSON_OBJECT('similarity', 98.5), '2026-03-24 14:47:02'),
  (6, 5, 2, 2, 'GPIO', 'info', 'Seat-02 继电器闭合，台灯已开启', JSON_OBJECT('channel', 2, 'action', 'on'), '2026-03-24 14:47:02'),
  (7, 1, NULL, NULL, 'SYS', 'info', '认证链路执行完成，系统恢复监听状态', JSON_OBJECT('flow_state', 'idle'), '2026-03-24 14:47:03'),
  (8, 4, NULL, NULL, 'MQTT', 'info', '环境数据更新：温度 25.8°C / 湿度 43.7%', JSON_OBJECT('temperature_c', 25.8, 'humidity_percent', 43.7), '2026-03-24 14:42:00'),
  (9, 1, NULL, NULL, 'AI', 'warning', '人脸比对失败，请重新摆正姿态后重试', JSON_OBJECT('similarity', 41.3), '2026-03-24 14:31:18'),
  (10, 5, 6, NULL, 'GPIO', 'info', 'Seat-06 保持断电待机', JSON_OBJECT('channel', 6, 'action', 'off'), '2026-03-24 14:28:31'),
  (11, 4, NULL, NULL, 'MQTT', 'info', '环境数据更新：温度 25.5°C / 湿度 47.2%', JSON_OBJECT('temperature_c', 25.5, 'humidity_percent', 47.2), '2026-03-24 14:38:00'),
  (12, 3, NULL, 6, 'Serial', 'info', 'RFID 卡片 00 11 22 06 刷入', JSON_OBJECT('rfid_uid', '00 11 22 06'), '2026-03-24 14:20:10');

SET FOREIGN_KEY_CHECKS = 1;
