/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.scrobble

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class LastFmBatchOutcomeTest {
    @Test fun settlesAcceptedAndPermanentlyIgnoredItems() {
        val json = JSONObject().put(
            "scrobbles",
            JSONObject()
                .put("attr", JSONObject().put("accepted", 1).put("ignored", 1))
                .put(
                    "scrobble",
                    JSONArray()
                        .put(JSONObject().put("ignoredMessage", JSONObject().put("code", "0")))
                        .put(JSONObject().put("ignoredMessage", JSONObject().put("code", "3"))),
                ),
        )
        val outcome = LastFm.parseBatchOutcome(json, batchSize = 2)
        assertEquals(1, outcome.accepted)
        assertEquals(setOf(0, 1), outcome.settledIndices)
    }

    @Test fun parsesSingleObjectResponse() {
        val json = JSONObject().put(
            "scrobbles",
            JSONObject()
                .put("@attr", JSONObject().put("accepted", 0).put("ignored", 1))
                .put("scrobble", JSONObject().put("ignoredMessage", JSONObject().put("code", "2"))),
        )
        val outcome = LastFm.parseBatchOutcome(json, batchSize = 1)
        assertEquals(0, outcome.accepted)
        assertEquals(setOf(0), outcome.settledIndices)
    }

    @Test fun fallsBackToAcceptedCountWhenItemsMissing() {
        val json = JSONObject().put(
            "scrobbles",
            JSONObject().put("attr", JSONObject().put("accepted", 2)),
        )
        val outcome = LastFm.parseBatchOutcome(json, batchSize = 3)
        assertEquals(2, outcome.accepted)
        assertEquals(setOf(0, 1), outcome.settledIndices)
    }
}
