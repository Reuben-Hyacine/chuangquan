CREATE TABLE IF NOT EXISTS app_user (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    identity_key VARCHAR(160) NOT NULL UNIQUE,
    display_name VARCHAR(80) NOT NULL,
    role VARCHAR(20) NOT NULL,
    phone_cipher VARCHAR(255),
    phone_masked VARCHAR(20)
);

CREATE TABLE IF NOT EXISTS admin_user (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(80) NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    role VARCHAR(20) NOT NULL,
    active BOOLEAN NOT NULL
);

CREATE TABLE IF NOT EXISTS volunteer (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES app_user(id),
    real_name VARCHAR(80) NOT NULL,
    community VARCHAR(100) NOT NULL,
    status VARCHAR(20) NOT NULL,
    volunteer_no VARCHAR(40) UNIQUE,
    result VARCHAR(500),
    relation VARCHAR(20) NOT NULL DEFAULT '本人',
    id_card_cipher VARCHAR(255),
    id_card_masked VARCHAR(40),
    id_card_hash VARCHAR(64),
    birth_date DATE,
    gender VARCHAR(8),
    avatar_file_id VARCHAR(180),
    verify_status VARCHAR(20) NOT NULL DEFAULT 'UNVERIFIED',
    verify_method VARCHAR(20),
    verified_at DATETIME(3),
    created_at DATETIME(3) NOT NULL
);

CREATE TABLE IF NOT EXISTS activity (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    title VARCHAR(120) NOT NULL,
    type VARCHAR(30) NOT NULL,
    description VARCHAR(2000) NOT NULL,
    start_at DATETIME(3) NOT NULL,
    end_at DATETIME(3) NOT NULL,
    address VARCHAR(300) NOT NULL,
    lat DECIMAL(10,7) NOT NULL,
    lng DECIMAL(10,7) NOT NULL,
    radius_m INT NOT NULL,
    quota INT NOT NULL,
    status VARCHAR(20) NOT NULL
);

CREATE TABLE IF NOT EXISTS enrollment (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    activity_id BIGINT NOT NULL REFERENCES activity(id),
    user_id BIGINT NOT NULL REFERENCES app_user(id),
    volunteer_id BIGINT REFERENCES volunteer(id),
    created_at DATETIME(3) NOT NULL
);

CREATE TABLE IF NOT EXISTS checkin (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    enrollment_id BIGINT NOT NULL REFERENCES enrollment(id),
    activity_id BIGINT NOT NULL REFERENCES activity(id),
    user_id BIGINT NOT NULL REFERENCES app_user(id),
    volunteer_id BIGINT REFERENCES volunteer(id),
    type VARCHAR(10) NOT NULL,
    checked_at DATETIME(3) NOT NULL,
    minutes INT NOT NULL,
    file_id VARCHAR(180) NOT NULL,
    lat DECIMAL(10,7) NOT NULL,
    lng DECIMAL(10,7) NOT NULL,
    accuracy DOUBLE,
    UNIQUE (enrollment_id, type)
);

CREATE TABLE IF NOT EXISTS report (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES app_user(id),
    source VARCHAR(20) NOT NULL,
    type VARCHAR(30) NOT NULL,
    description VARCHAR(1000) NOT NULL,
    file_ids VARCHAR(1500) NOT NULL,
    lat DECIMAL(10,7) NOT NULL,
    lng DECIMAL(10,7) NOT NULL,
    address VARCHAR(300) NOT NULL,
    status VARCHAR(20) NOT NULL,
    result VARCHAR(500),
    created_at DATETIME(3) NOT NULL,
    request_key VARCHAR(80),
    UNIQUE (user_id, request_key)
);

CREATE TABLE IF NOT EXISTS point_log (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES app_user(id),
    volunteer_id BIGINT REFERENCES volunteer(id),
    points INT NOT NULL,
    rule VARCHAR(30) NOT NULL,
    reference_id BIGINT NOT NULL,
    created_at DATETIME(3) NOT NULL,
    UNIQUE (rule, reference_id)
);

CREATE TABLE IF NOT EXISTS reward (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    type VARCHAR(30) NOT NULL,
    description VARCHAR(2000) NOT NULL,
    points INT NOT NULL,
    stock INT NOT NULL,
    per_user_limit INT NOT NULL,
    valid_until DATETIME(3),
    status VARCHAR(20) NOT NULL
);

CREATE TABLE IF NOT EXISTS redeem_order (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES app_user(id),
    reward_id BIGINT NOT NULL REFERENCES reward(id),
    reward_name VARCHAR(120) NOT NULL,
    points INT NOT NULL,
    redeem_code VARCHAR(12) NOT NULL UNIQUE,
    request_key VARCHAR(80),
    status VARCHAR(20) NOT NULL,
    created_at DATETIME(3) NOT NULL,
    handled_at DATETIME(3),
    handled_by BIGINT,
    UNIQUE (user_id, request_key)
);

CREATE TABLE IF NOT EXISTS notice (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    title VARCHAR(120) NOT NULL,
    content VARCHAR(12000) NOT NULL,
    status VARCHAR(20) NOT NULL,
    publish_at DATETIME(3)
);

CREATE TABLE IF NOT EXISTS article (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    title VARCHAR(120) NOT NULL,
    content VARCHAR(12000) NOT NULL,
    cover_file_id VARCHAR(180),
    status VARCHAR(20) NOT NULL,
    publish_at DATETIME(3)
);

CREATE TABLE IF NOT EXISTS audit_log (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    admin_id BIGINT NOT NULL REFERENCES admin_user(id),
    action VARCHAR(80) NOT NULL,
    target_id BIGINT,
    created_at DATETIME(3) NOT NULL
);
