package com.sanguo.plugin

internal object SanguoBridge {
    @Volatile var previousImeId: String? = null
    @Volatile var pendingCommitText: String? = null
    @Volatile var returnToPrevious: (() -> Boolean)? = null
}
