package com.gesturecontrol

/**
 * 手势类型枚举
 */
enum class GestureType {
    /** 未检测到手势 */
    NONE,

    /** 手向上挥 - 执行上滑操作 */
    HAND_UP,

    /** 手向下挥 - 执行下滑操作 */
    HAND_DOWN,

    /** 竖大拇指 - 执行点赞操作 */
    THUMBS_UP
}
