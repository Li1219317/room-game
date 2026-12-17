package com.shanyangcode.roomgame.service.config;

import cn.hutool.core.lang.Snowflake;
import cn.hutool.core.util.IdUtil;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 雪花 ID：全局单例。多实例部署时每个实例必须配置不同的 worker-id，否则可能生成重复 ID
 */
@Configuration
public class SnowflakeConfig {

    @Bean
    public Snowflake snowflake(@Value("${snowflake.worker-id:1}") long workerId,
                               @Value("${snowflake.datacenter-id:1}") long datacenterId) {
        return IdUtil.getSnowflake(workerId, datacenterId);
    }
}
