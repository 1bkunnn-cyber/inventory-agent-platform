CREATE TABLE IF NOT EXISTS fm_team_admission (
 tenant_id BIGINT PRIMARY KEY
) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS fm_team_cursor (
 singleton TINYINT PRIMARY KEY, last_tenant BIGINT NOT NULL
) ENGINE=InnoDB;
INSERT IGNORE INTO fm_team_cursor(singleton,last_tenant) VALUES(1,0);
