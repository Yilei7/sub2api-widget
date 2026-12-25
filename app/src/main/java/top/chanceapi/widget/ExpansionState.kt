package top.chanceapi.widget

/** 当前列表与展开偏好的同一份状态，用来判断按钮动作和每一张卡片。 */
internal class ExpansionState(
    accountKeys: Collection<String>,
    private val savedKeys: Set<String>
) {
    enum class Action { NONE, EXPAND, COLLAPSE }

    private val visibleKeys = accountKeys.toSet()
    val expandedKeys: Set<String> = visibleKeys.intersect(savedKeys)
    val action: Action = when {
        visibleKeys.isEmpty() -> Action.NONE
        expandedKeys.size == visibleKeys.size -> Action.COLLAPSE
        else -> Action.EXPAND
    }

    /** 执行按钮上写明的动作，而不是按收到广播的时刻重新反转。 */
    fun apply(action: Action): Set<String> = when (action) {
        Action.EXPAND -> savedKeys + visibleKeys
        Action.COLLAPSE -> savedKeys - visibleKeys
        Action.NONE -> savedKeys
    }

    fun toggle(key: String): Set<String> = when {
        key !in visibleKeys -> savedKeys
        key in expandedKeys -> savedKeys - key
        else -> savedKeys + key
    }
}
