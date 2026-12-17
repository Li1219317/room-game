package com.shanyangcode.roomgame.realtime.config;

import cn.hutool.core.lang.Snowflake;
import cn.hutool.core.util.IdUtil;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 雪花 ID：与 room-service 使用不同的 worker-id，避免两个服务生成重复 ID
 */
@Configuration
public class SnowflakeConfig {

    @Bean
    public Snowflake snowflake(@Value("${snowflake.worker-id:2}") long workerId,
                               @Value("${snowflake.datacenter-id:1}") long datacenterId) {
        return IdUtil.getSnowflake(workerId, datacenterId);
    }
}
