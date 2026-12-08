package space.vvvion.shell.vpn

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.util.Base64

class ConnectAccountWireTest {
    private val now = Instant.parse("2026-12-08T11:00:00Z").toEpochMilli()
    private val expiry = "2027-01-08T11:00:00.000Z"
    private val statusExpiry = Instant.parse(expiry).toEpochMilli()
    private val node = ConnectAccountWire.Node("node-1", "Warsaw", "hy2")
    private val uri = "hysteria2://example-auth@vpn.example.test:443?sni=vpn.example.test#Warsaw"

    private fun status() = JSONObject()
        .put("status", "active")
        .put("plan", JSONObject().put("id", "base").put("title", "Базовый"))
        .put("expiresAt", expiry)
        .put("quota", JSONObject().put("limitBytes", 108_000_000_000L)
            .put("usedBytes", JSONObject.NULL).put("remainingBytes", JSONObject.NULL))
        .put("servers", JSONArray().put(JSONObject().put("id", node.id).put("name", node.name).put("protocol", node.protocol)))

    private fun profile(body: String = "#profile-title: VVVION\n$uri") = JSONObject()
        .put("serverId", node.id)
        .put("format", "vvvion-subscription-base64")
        .put("profileBase64", Base64.getEncoder().encodeToString(body.toByteArray(Charsets.UTF_8)))
        .put("subscriptionExpiresAt", expiry)
        .put("credentialExpiresAt", JSONObject.NULL)
        .put("credentialScope", "account")

    @Test fun activeQuotaAndUnknownUsage() {
        val value = ConnectAccountWire.status(status())
        assertEquals(ConnectAccountWire.Access.ACTIVE, value.access)
        assertEquals("Базовый", value.plan)
        assertEquals(108_000_000_000L, value.limit)
        assertNull(value.used)
        assertNull(value.remaining)
        assertEquals(listOf(node), value.nodes)
        assertEquals("actor-a", ConnectAccountWire.actor(JSONObject().put("user", JSONObject().put("id", "actor-a"))))
    }

    @Test fun decodesExactSingleServerWireFormat() {
        val parsed = ConnectAccountWire.profile(profile(), node, statusExpiry, now)
        assertEquals(1, parsed.value.nodes.size)
        assertEquals("Warsaw", parsed.value.nodes.single().label())
        assertEquals(statusExpiry, parsed.expiresAt)
    }

    @Test fun honorsShorterCredentialExpiryEvenForSharedKeys() {
        val raw = profile().put("credentialScope", "shared").put("credentialExpiresAt", "2026-12-09T11:00:00Z")
        val key = ConnectAccountWire.profile(raw, node, statusExpiry, now)
        assertEquals(Instant.parse("2026-12-09T11:00:00Z").toEpochMilli(), key.expiresAt)
        assertThrows(IllegalArgumentException::class.java) {
            ConnectAccountWire.profile(raw, node, now, now)
        }
    }

    @Test fun rejectsWrongIdentityProtocolOrExtraServer() {
        assertThrows(IllegalArgumentException::class.java) {
            ConnectAccountWire.profile(profile().put("serverId", "other"), node, statusExpiry, now)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ConnectAccountWire.profile(profile(), node.copy(protocol = "vless"), statusExpiry, now)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ConnectAccountWire.profile(profile("$uri\n$uri"), node, statusExpiry, now)
        }
    }

    @Test fun rejectsServersReturnedForInactiveAccess() {
        assertThrows(IllegalArgumentException::class.java) {
            ConnectAccountWire.status(status().put("status", "blocked"))
        }
        val value = ConnectAccountWire.status(JSONObject().put("status", "missing").put("servers", JSONArray()))
        assertEquals(ConnectAccountWire.Access.MISSING, value.access)
        assertTrue(value.nodes.isEmpty())
    }
}
