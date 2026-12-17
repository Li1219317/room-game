-- ============================================================
-- 房间对战（五子棋）建库脚本
-- 手动执行：mysql -uroot -p < schema.sql
-- 说明：本脚本只建业务表，对局中的实时状态在 Redis，不落 MySQL
-- ============================================================

CREATE DATABASE IF NOT EXISTS room_game DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE room_game;

-- 玩家：演示项目只存昵称
CREATE TABLE IF NOT EXISTS game_user
(
    id          BIGINT      NOT NULL COMMENT '雪花ID',
    nickname    VARCHAR(32) NOT NULL COMMENT '昵称',
    create_time DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id)
) ENGINE = InnoDB COMMENT '玩家表';

-- 房间：只存房间生命周期信息，不存棋盘
CREATE TABLE IF NOT EXISTS room
(
    id          BIGINT      NOT NULL COMMENT '雪花ID',
    room_code   CHAR(6)     NOT NULL COMMENT '6位房间码',
    name        VARCHAR(64) NOT NULL COMMENT '房间名',
    owner_id    BIGINT      NOT NULL COMMENT '房主',
    status      TINYINT     NOT NULL DEFAULT 0 COMMENT '0-等待 1-对局中 2-已结束',
    create_time DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_room_code (room_code)
) ENGINE = InnoDB COMMENT '房间表';

-- 房间成员（座位）：seat 1 黑先手，2 白
-- (room_id, user_id) 保证重复加入幂等；(room_id, seat) 是并发抢座的兜底约束
CREATE TABLE IF NOT EXISTS room_member
(
    id          BIGINT      NOT NULL COMMENT '雪花ID',
    room_id     BIGINT      NOT NULL,
    user_id     BIGINT      NOT NULL,
    seat        TINYINT     NOT NULL COMMENT '1-黑 2-白',
    nickname    VARCHAR(32) NOT NULL COMMENT '昵称冗余，实时服务渲染玩家名时免回表',
    create_time DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_room_user (room_id, user_id),
    UNIQUE KEY uk_room_seat (room_id, seat),
    KEY idx_user (user_id)
) ENGINE = InnoDB COMMENT '房间成员表';

-- 对局事件日志：每一次落子都追加一行，用于复盘 / 断线补帧 / 审计
-- 权威状态在 Redis，这里只是「事实日志」，即使写失败也不影响对局继续
CREATE TABLE IF NOT EXISTS room_event
(
    id          BIGINT       NOT NULL COMMENT '雪花ID',
    room_id     BIGINT       NOT NULL,
    seq         INT          NOT NULL COMMENT '房间内自增序号，由 Redis INCR 生成',
    type        VARCHAR(16)  NOT NULL COMMENT '事件类型，如 MOVE',
    user_id     BIGINT       NULL COMMENT '触发者',
    payload     VARCHAR(512) NOT NULL COMMENT '事件内容 JSON',
    create_time DATETIME(3)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_room_seq (room_id, seq)
) ENGINE = InnoDB COMMENT '对局事件日志';
