package com.shanyangcode.roomgame.realtime.protocol;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;

/**
 * 统一消息信封拼装工具，避免各处手写字符串拼 JSON
 * 信封固定为 {"type":"MOVE","data":{...}}，新增消息类型只需要新增 type 常量
 */
public final class Msg {

    private Msg() {
    }

    public static String of(String type, Object data) {
        JSONObject msg = new JSONObject();
        msg.set("type", type);
        // 显式转成 JSON 再放进去：bean 交给 hutool 的 JSON 转换器处理，避免序列化出空对象
        msg.set("data", data == null ? new JSONObject() : JSONUtil.parse(data));
        return JSONUtil.toJsonStr(msg);
    }

    public static String error(String message) {
        JSONObject msg = new JSONObject();
        msg.set("type", WsType.ERROR);
        msg.set("msg", message);
        return JSONUtil.toJsonStr(msg);
    }
}
