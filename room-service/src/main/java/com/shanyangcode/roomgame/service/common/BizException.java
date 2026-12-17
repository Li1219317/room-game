package com.shanyangcode.roomgame.service.common;

/**
 * 业务异常：由全局异常处理器统一转成 Result，避免每个接口里写 if-return 分支
 */
public class BizException extends RuntimeException {

    private final int code;

    public BizException(String message) {
        this(400, message);
    }

    public BizException(int code, String message) {
        super(message);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}
