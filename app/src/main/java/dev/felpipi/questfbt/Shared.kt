package dev.felpipi.questfbt

/** State shared between the UI and the service. */
object Shared {
    val cfg = Cfg()
    val estimator = BodyEstimator()
    @Volatile var running = false
    @Volatile var rxPerSec = 0
    @Volatile var headY = 0f
    @Volatile var status = "Parado"
    @Volatile var oscQuerySeen = false
    @Volatile var reannounce = false   // pedido do botão "Reanunciar ao VRChat"
    @Volatile var lastHttp = "-"       // last OSCQuery HTTP request seen (diagnostics)
    @Volatile var udpPackets = 0       // UDP packets received on the OSC port (diagnostics)
    @Volatile var lastUdpAddr = "-"    // last OSC address received (diagnostics)
    @Volatile var avatarId = ""
    @Volatile var activeProfile: String? = null
    @Volatile var autoProfile = true
    @Volatile var uiPose = 0        // 0 auto,1 sit,2 cross legged,3 kneel,4 lie back,5 lie left,6 lie right
    @Volatile var avatarPose = 0    // set by the avatar parameter QuestPose (0 = ignore)
    @Volatile var liveFrame: Frame? = null   // last real frame (VRChat), for the visualizer
    @Volatile var liveHead: V3? = null
    @Volatile var liveLh: V3? = null
    @Volatile var liveRh: V3? = null
    @Volatile var cfgVersion = 0    // bumped when the service swaps the config (profile change)
}
