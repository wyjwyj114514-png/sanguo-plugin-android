package com.sanguo.plugin

internal object SanguoBridge {
    @Volatile var previousImeId: String? = null
    @Volatile var pending: Expansion.Change? = null
    @Volatile var pendingUndo = false
    @Volatile var pendingRedo = false
    @Volatile var insertOnly = false
    @Volatile var returnToPrevious: (() -> Boolean)? = null
}
