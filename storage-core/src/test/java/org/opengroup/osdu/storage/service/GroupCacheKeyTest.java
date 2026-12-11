/*
 * Copyright 2026 Microsoft Corporation
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.opengroup.osdu.storage.service;

import org.junit.jupiter.api.Test;
import org.opengroup.osdu.core.common.model.http.DpsHeaders;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GroupCacheKeyTest {

    // These two tokens have the same CRC32C checksum.
    private static final String TOKEN_A = "Bearer token-suEbWgV0Yh";
    private static final String TOKEN_B = "Bearer token-Mklf9LByuQ";

    @Test
    void tokensWithTheSameCrc32cGetDifferentKeys() {
        assertNotEquals(key("opendes", TOKEN_A), key("opendes", TOKEN_B));
    }

    @Test
    void separatorInsideAFieldDoesNotMoveTheFieldBoundary() {
        assertNotEquals(key("opendes:x", "Bearer y"), key("opendes", "x:Bearer y"));
    }

    @Test
    void sameCallerGetsTheSameKey() {
        assertEquals(key("opendes", TOKEN_A), key("opendes", TOKEN_A));
    }

    @Test
    void keyIsVersionedAndDoesNotContainTheCredential() {
        String key = key("opendes", TOKEN_A);
        assertTrue(key.startsWith("entitlement-groups:v2:"));
        assertFalse(key.contains("token-"));
    }

    @Test
    void userIdIsPartOfTheKey() {
        assertNotEquals(key("opendes", TOKEN_A, "user-a"), key("opendes", TOKEN_A, "user-b"));
    }

    private static String key(String partition, String authorization) {
        return key(partition, authorization, null);
    }

    private static String key(String partition, String authorization, String userId) {
        DpsHeaders headers = new DpsHeaders();
        headers.put(DpsHeaders.DATA_PARTITION_ID, partition);
        headers.put(DpsHeaders.AUTHORIZATION, authorization);
        if (userId != null) {
            headers.put(DpsHeaders.USER_ID, userId);
        }
        return EntitlementsAndCacheServiceImpl.getGroupCacheKey(headers);
    }
}
