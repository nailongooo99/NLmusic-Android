-- MySQL 8.0+ / MariaDB 10.6+. Apply to a dedicated database using an administrative account.
-- All stored timestamps are UTC; Asia/Shanghai display is handled by the dashboard.
CREATE TABLE IF NOT EXISTS analytics_installations (
  id CHAR(64) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
  brand VARCHAR(60) NOT NULL, model VARCHAR(80) NOT NULL,
  soc_vendor VARCHAR(60) NOT NULL, soc VARCHAR(80) NOT NULL,
  os VARCHAR(30) NOT NULL, sdk SMALLINT UNSIGNED NOT NULL, app VARCHAR(20) NOT NULL,
  first_seen DATETIME(6) NOT NULL, last_seen DATETIME(6) NOT NULL,
  country CHAR(2) CHARACTER SET ascii NOT NULL DEFAULT 'ZZ',
  INDEX ix_last_seen (last_seen)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS analytics_visits (
  installation_id CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  visit_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  session_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  page VARCHAR(24) CHARACTER SET ascii NOT NULL,
  country CHAR(2) CHARACTER SET ascii NOT NULL DEFAULT 'ZZ',
  os VARCHAR(30) NOT NULL,
  started_at DATETIME(6) NOT NULL, ended_at DATETIME(6) NOT NULL,
  elapsed INT UNSIGNED NOT NULL DEFAULT 0,
  closed TINYINT(1) NOT NULL DEFAULT 0,
  received_at DATETIME(6) NOT NULL,
  PRIMARY KEY (installation_id, visit_id),
  INDEX ix_started (started_at), INDEX ix_ended (ended_at),
  INDEX ix_active (closed, received_at), INDEX ix_session (installation_id, session_id),
  CONSTRAINT fk_visit_install FOREIGN KEY (installation_id) REFERENCES analytics_installations(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE IF NOT EXISTS analytics_names (
  kind ENUM('model','soc') NOT NULL,
  code VARCHAR(80) NOT NULL,
  market_name VARCHAR(100) NOT NULL,
  PRIMARY KEY (kind,code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
-- Verified example mappings (extend only with manufacturer documentation).
-- https://www.oppo.com/cn/smartphones/series-find-x/find-x8s/specs/
-- https://docs.qualcomm.com/doc/87-71408-1/87-71408-1_REV_G_Snapdragon_8_gen_3_Mobile_Platform_Product_Brief.pdf
INSERT INTO analytics_names(kind,code,market_name) VALUES
('model','PKT110','OPPO Find X8s'),
('soc','SM8650','Snapdragon 8 Gen 3'),
('soc','SM8650-AA','Snapdragon 8 Gen 3'),
('soc','SM8650-AB','Snapdragon 8 Gen 3'),
('soc','SM8650-AC','Snapdragon 8 Gen 3')
ON DUPLICATE KEY UPDATE market_name=VALUES(market_name);
