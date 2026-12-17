package com.shanyangcode.roomgame.service.common;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

/**
 * 统一返回体。data 永远不为 null（错误时给空对象），避免前端做两套判空
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Accessors(chain = true)
public class Result<T> {

    private Integer code;
    private String msg;
    private T data;

    public static <T> Result<T> success(T data) {
        return new Result<T>().setCode(200).setMsg("成功").setData(data);
    }

    public static <T> Result<T> error(String msg) {
        return new Result<T>().setCode(500).setMsg(msg).setData(null);
    }

    public static <T> Result<T> error(Integer code, String msg) {
        return new Result<T>().setCode(code).setMsg(msg).setData(null);
    }

    public static <T> Result<T> badRequest(String msg) {
        return new Result<T>().setCode(400).setMsg(msg).setData(null);
    }
}
