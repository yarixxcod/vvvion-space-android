package space.vvvion.app.vpn

import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView

/** The Connect screen with sample servers and a day of its journal. */
object ConnectPreview {
    fun show(activity: ComponentActivity, light: Boolean, on: Boolean) {
        val view = ComposeView(activity)
        activity.setContentView(view)
        // The real screen keeps away from the bars by itself.
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(activity.findViewById(android.R.id.content)) { root, all -> val bars = all.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()); root.setPadding(bars.left, bars.top, bars.right, bars.bottom); all }
        val panel = ConnectPanel(view, null, light, object : ConnectPanel.Actions {
            override fun close() { }
            override fun power() { }
            override fun refresh() { }
            override fun enterLink() { }
            override fun pick(index: Int) { }
            override fun mode(value: Int) { }
            override fun dns() { }
            override fun apps() { }
            override fun system() { }
            override fun licenses() { }
            override fun cabinet() { }
            override fun sites(direct: Boolean, list: List<String>) { }
            override fun ping(index: Int) = intArrayOf(48, 92, 210)[index % 3]
            override fun clearJournal() { }
        })
        panel.cabinet = CabinetStore(space.vvvion.app.SampleWire(activity), activity)
        panel.show(ConnectView().apply {
            linked = true; link = "https://vvvion.space/api/vpn/sample-sample-sample"; selected = 1; serverName = "Нидерланды, Амстердам"; mode = 1
            servers = listOf(ConnectServer(0, "Германия, Франкфурт", "Hysteria2"), ConnectServer(1, "Нидерланды, Амстердам", "VLESS"), ConnectServer(2, "Казахстан, Алматы", "Hysteria2"))
            direct = listOf("kaspi.kz", "gosuslugi.ru", "2gis.kz"); proxied = listOf("youtube.com"); quota = "38 ГБ из 100 ГБ"; spent = .38f; expires = "26 января 2027"
        })
        val hour0 = System.currentTimeMillis() / 3_600_000L
        panel.sampleHours = (0..19L).associate { hour0 - it to longArrayOf(38, 210, 95, 12, 4, 160, 420, 30, 0, 0, 2, 1, 1, 3, 60, 130, 88, 240, 310, 45)[it.toInt()] * 1_000_000L }
        if (on) panel.pulse((0..60).map { val wave = kotlin.math.sin(it / 5.0) + kotlin.math.sin(it / 2.3) * .6 + 1.7; (wave * 780_000).toLong() to (wave * 90_000 + (it % 7) * 24_000).toLong() })
        panel.state(if (on) VpnSession.State.ON else VpnSession.State.OFF)
        val now = System.currentTimeMillis(); val hour = 3_600_000L
        panel.feed(listOf(
            VpnJournal.Event(now - 20 * hour, VpnJournal.Kind.ON, VpnJournal.Cause.USER, "Амстердам", "Wi-Fi", 0),
            VpnJournal.Event(now - 11 * hour, VpnJournal.Kind.LOST, VpnJournal.Cause.NETWORK_CHANGED, "Амстердам", "Wi-Fi → мобильная", 0),
            VpnJournal.Event(now - 11 * hour + 9_000, VpnJournal.Kind.BACK, VpnJournal.Cause.NETWORK_CHANGED, "Амстердам", "Мобильная", 9_000),
            VpnJournal.Event(now - 4 * hour, VpnJournal.Kind.LOST, VpnJournal.Cause.SERVER, "Амстердам", "Мобильная", 0),
            VpnJournal.Event(now - 3 * hour, VpnJournal.Kind.BACK, VpnJournal.Cause.SERVER, "Франкфурт", "Wi-Fi", hour)))
        if (on) panel.feed(VpnWatch.View(182_000, 2_400_000, 48_000_000, 1_240_000_000, mapOf(0 to 48, 1 to 92, 2 to 210), 1))
    }
}
