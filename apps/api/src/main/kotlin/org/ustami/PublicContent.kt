package org.ustami

import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component

/** A server reachable from outside does not start until the owner has explicitly decided whether to show draft tasks. */
@Component
class PublicContent(@Value("\${server.address}") address: String, @Value("\${server.forward-headers-strategy}") forwarded: String,
                    @Value("\${USTAMI_PUBLISHED_CONTENT_ONLY:}") choice: String) {
    init {
        val local = address in setOf("127.0.0.1", "::1", "localhost") && forwarded.equals("none", ignoreCase = true)
        check(local || choice.isNotBlank()) {
            "Set USTAMI_PUBLISHED_CONTENT_ONLY=true for a public server, or false for a test server that may show drafts"
        }
    }
}
