package space.vvvion.app

import java.security.MessageDigest
import java.security.SecureRandom

internal data class ProofSign(val sign: String, val ru: String, val en: String) { val name get() = tr(ru, en, en) }
/** The same list in the same order as on the site (src/lib/calls/proof.ts). */
internal val PROOF_SIGNS = listOf(
    ProofSign("🐶", "собака", "dog"), ProofSign("🐱", "кот", "cat"), ProofSign("🦊", "лиса", "fox"), ProofSign("🐻", "медведь", "bear"),
    ProofSign("🐼", "панда", "panda"), ProofSign("🦁", "лев", "lion"), ProofSign("🐸", "лягушка", "frog"), ProofSign("🐵", "обезьяна", "monkey"),
    ProofSign("🐧", "пингвин", "penguin"), ProofSign("🦉", "сова", "owl"), ProofSign("🦄", "единорог", "unicorn"), ProofSign("🐝", "пчела", "bee"),
    ProofSign("🦋", "бабочка", "butterfly"), ProofSign("🐢", "черепаха", "turtle"), ProofSign("🐙", "осьминог", "octopus"), ProofSign("🐳", "кит", "whale"),
    ProofSign("🌵", "кактус", "cactus"), ProofSign("🌲", "ёлка", "pine"), ProofSign("🌻", "подсолнух", "sunflower"), ProofSign("🍁", "лист", "leaf"),
    ProofSign("🍄", "гриб", "mushroom"), ProofSign("🌍", "планета", "planet"), ProofSign("🌙", "месяц", "moon"), ProofSign("⭐", "звезда", "star"),
    ProofSign("🔥", "огонь", "fire"), ProofSign("🌈", "радуга", "rainbow"), ProofSign("⚡", "молния", "lightning"), ProofSign("☂️", "зонт", "umbrella"),
    ProofSign("🍎", "яблоко", "apple"), ProofSign("🍌", "банан", "banana"), ProofSign("🍉", "арбуз", "watermelon"), ProofSign("🍓", "клубника", "strawberry"),
    ProofSign("🍒", "вишня", "cherry"), ProofSign("🍋", "лимон", "lemon"), ProofSign("🥕", "морковь", "carrot"), ProofSign("🌽", "кукуруза", "corn"),
    ProofSign("🍞", "хлеб", "bread"), ProofSign("🧀", "сыр", "cheese"), ProofSign("🍕", "пицца", "pizza"), ProofSign("🎂", "торт", "cake"),
    ProofSign("⚽", "мяч", "ball"), ProofSign("🎸", "гитара", "guitar"), ProofSign("🎺", "труба", "trumpet"), ProofSign("🥁", "барабан", "drum"),
    ProofSign("🎲", "кубик", "dice"), ProofSign("🎯", "мишень", "target"), ProofSign("🏆", "кубок", "cup"), ProofSign("🎁", "подарок", "gift"),
    ProofSign("🚗", "машина", "car"), ProofSign("🚲", "велосипед", "bicycle"), ProofSign("🚀", "ракета", "rocket"), ProofSign("⛵", "парусник", "sailboat"),
    ProofSign("✈️", "самолёт", "plane"), ProofSign("🚂", "поезд", "train"), ProofSign("⚓", "якорь", "anchor"), ProofSign("🏠", "дом", "house"),
    ProofSign("🔑", "ключ", "key"), ProofSign("💡", "лампа", "lamp"), ProofSign("⏰", "будильник", "alarm clock"), ProofSign("📚", "книги", "books"),
    ProofSign("✂️", "ножницы", "scissors"), ProofSign("🔔", "колокол", "bell"), ProofSign("👑", "корона", "crown"), ProofSign("💎", "алмаз", "diamond"),
)
private val WORD = Regex("^[0-9a-f]{64}$")
private val KEY = Regex("^a=fingerprint:(\\S+) ([0-9a-f:]+)\\s*$", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
internal fun digest(text: String) = hex(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()))
/** The fingerprint of the key in a letter. Several different ones are not trusted at all. */
internal fun keyOf(sdp: String): String? = KEY.findAll(sdp).map { it.groupValues[1].lowercase() + " " + it.groupValues[2].lowercase().replace(":", "") }.toSet().singleOrNull()
internal fun signsOf(caller: String, callee: String, one: String, two: String): List<ProofSign> {
    val all = digest("vvvion-call-1|$caller|$callee|$one|$two")
    return List(4) { PROOF_SIGNS[all.substring(it * 2, it * 2 + 2).toInt(16) % PROOF_SIGNS.size] }
}

/**
 * Four pictures both sides of a call compare aloud. They come from the keys of the two devices, so a server that put itself in the
 * middle would show different ones. The caller first sends only a hash of a random number and opens it after the other number has come:
 * nobody can pick keys until the pictures happen to match. [show] gets null when a key changed in the middle.
 */
internal class CallProof(private val show: (List<ProofSign>?) -> Unit) {
    private val own = hex(ByteArray(32).also { SecureRandom().nextBytes(it) })
    private var near: String? = null
    private var far: String? = null
    private var commit = ""
    private var other = ""
    private var shown = false
    private var broken = false
    private fun spoil() { broken = true; if (shown) show(null) }
    private fun near(sdp: String) { val key = keyOf(sdp); if (key == null || near != null && near != key) spoil() else near = key }
    private fun far(sdp: String) { val key = keyOf(sdp); if (key == null || far != null && far != key) spoil() else far = key }
    /** What goes along with an own letter: its name and the word. */
    fun write(offer: Boolean, sdp: String): Pair<String, String>? { near(sdp); return if (offer) "commit" to digest(own) else if (commit.isNotEmpty()) "nonce" to own else null }
    /** Reads a letter of the other side. The answer to an answer is the own number, now that nothing can be changed. */
    fun read(offer: Boolean, sdp: String, word: String): String? {
        far(sdp)
        if (!WORD.matches(word)) return null
        if (offer) { if (commit.isNotEmpty() && commit != word) spoil(); if (commit.isEmpty()) commit = word; return null }
        if (other.isNotEmpty()) { if (other != word) spoil(); return null }
        other = word
        val a = near; val b = far
        if (a != null && b != null) done(a, b, own, word)
        return own
    }
    fun open(nonce: String) {
        if (other.isNotEmpty() || commit.isEmpty() || !WORD.matches(nonce)) return
        if (digest(nonce) != commit) { spoil(); return }
        other = nonce
        val a = far; val b = near
        if (a != null && b != null) done(a, b, nonce, own)
    }
    private fun done(caller: String, callee: String, one: String, two: String) { if (!broken) { shown = true; show(signsOf(caller, callee, one, two)) } }
}
