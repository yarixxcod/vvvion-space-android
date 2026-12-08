package space.vvvion.shell.vpn

import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.time.Instant
import java.util.Base64

internal object ConnectAccountWire {
    enum class Access { ACTIVE, MISSING, EXPIRED, BLOCKED, QUOTA }
    data class Node(val id: String, val name: String, val protocol: String)
    data class Status(
        val access: Access,
        val plan: String?,
        val expiresAt: Long?,
        val limit: Long?,
        val used: Long?,
        val remaining: Long?,
        val nodes: List<Node>
    )
    class Profile(val value: VpnProfile, val expiresAt: Long)

    private val id = Regex("[A-Za-z0-9_-]{1,80}")
    private val profileText = Regex("(?i)^(vless|hysteria2|hy2)://[^\\s]+$")
    private val base64 = Regex("[A-Za-z0-9+/]+={0,2}")

    fun actor(json: JSONObject): String = json.optJSONObject("user")
        ?.typed("id")?.takeIf { it.isNotBlank() && it.length <= 160 }
        ?: throw IllegalArgumentException("Invalid Connect identity")

    fun status(json: JSONObject): Status {
        val access = when (json.typed("status")) {
            "active" -> Access.ACTIVE
            "missing" -> Access.MISSING
            "expired" -> Access.EXPIRED
            "blocked" -> Access.BLOCKED
            "quota" -> Access.QUOTA
            else -> throw IllegalArgumentException("Invalid Connect status")
        }
        val servers = json.optJSONArray("servers") ?: throw IllegalArgumentException("Invalid Connect servers")
        require(servers.length() <= 512 && (access == Access.ACTIVE || servers.length() == 0))
        val seen = hashSetOf<String>()
        val nodes = List(servers.length()) { i ->
            val item = servers.getJSONObject(i)
            val serverId = item.typed("id")
            val name = item.typed("name")
            val kind = item.typed("protocol")
            require(serverId != null && id.matches(serverId) && seen.add(serverId))
            require(name != null && name.isNotBlank() && name.length <= 200)
            require(kind != null && kind in setOf("vless", "hy2", "hysteria2"))
            Node(serverId, name, kind)
        }
        val expires = json.date("expiresAt")
        require(access != Access.ACTIVE || expires != null)
        val quota = json.optJSONObject("quota")
        return Status(access, json.optJSONObject("plan")?.typed("title")?.take(160), expires,
            quota?.bytes("limitBytes"), quota?.bytes("usedBytes"), quota?.bytes("remainingBytes"), nodes)
    }

    fun profile(json: JSONObject, selected: Node, statusExpires: Long, now: Long): Profile {
        require(json.typed("serverId") == selected.id && json.typed("format") == "vvvion-subscription-base64")
        require(json.typed("credentialScope") in setOf("account", "shared"))
        val subscription = json.date("subscriptionExpiresAt") ?: throw IllegalArgumentException("Missing Connect expiry")
        val key = json.date("credentialExpiresAt") ?: subscription
        val expiry = minOf(subscription, statusExpires, key)
        require(now < expiry)
        val encoded = json.typed("profileBase64")
            ?.takeIf { it.length in 4..32_768 && base64.matches(it) }
            ?: throw IllegalArgumentException("Invalid Connect profile format")
        val bytes = try {
            Base64.getDecoder().decode(encoded)
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("Invalid Connect profile encoding")
        }
        try {
            val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString().trim()
            // The currently deployed issuer prepends its fixed subscription metadata line.
            // Permit that header, but never additional routes or extra outbound records.
            val link = text.removePrefix("#profile-title: VVVION\n").trim()
            require(profileText.matches(link))
            val lineProtocol = link.substringBefore(':').lowercase()
            val expected = if (selected.protocol == "vless") setOf("vless") else setOf("hy2", "hysteria2")
            require(lineProtocol in expected)
            val parsed = VpnProfile.parse(text, null)
            require(parsed.nodes.size == 1 && parsed.skipped.isEmpty())
            return Profile(parsed, expiry)
        } finally {
            bytes.fill(0)
        }
    }

    private fun JSONObject.typed(field: String): String? = opt(field) as? String

    private fun JSONObject.date(field: String): Long? {
        if (isNull(field)) return null
        return try {
            Instant.parse(typed(field) ?: throw IllegalArgumentException()).toEpochMilli()
                .also { require(it in 0..253_402_300_799_999L) }
        } catch (_: Exception) { throw IllegalArgumentException("Invalid Connect date") }
    }

    // Reject floats or overflowing conversions. No unknown usage becomes zero.
    private fun JSONObject.bytes(field: String): Long? =
        when (val v = opt(field)) {
            is Long -> v.takeIf { it >= 0L }
            is Int -> v.toLong().takeIf { it >= 0L }
            else -> null
        }
}
