package dev.astra.items.api;

/** 统一的调用结果（成功/失败 + 提示 + 可选 aid）。 */
public record ApiResult(boolean ok, String message, long aid) {
    public static ApiResult success() {
        return new ApiResult(true, "", 0L);
    }

    public static ApiResult success(String message) {
        return new ApiResult(true, message, 0L);
    }

    public static ApiResult success(String message, long aid) {
        return new ApiResult(true, message, aid);
    }

    public static ApiResult failure(String message) {
        return new ApiResult(false, message, 0L);
    }
}
