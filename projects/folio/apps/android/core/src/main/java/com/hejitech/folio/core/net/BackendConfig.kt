package com.hejitech.folio.core.net

import kotlinx.serialization.Serializable

/**
 * Where the app talks to: the Folio Worker (every data call) and the shared Supabase project's auth
 * (sign-in only). Release builds use production; Debug builds can point both at the local stack.
 */
@Serializable
data class BackendConfig(
    val site: String,
    val supabaseUrl: String,
    val anonKey: String
) {
    val isLocal: Boolean get() = site.startsWith("http://")
    val mcpUrl: String get() = "${site.trimEnd('/')}/mcp"

    companion object {
        val PRODUCTION = BackendConfig(
            site = "https://folio.hejitech.workers.dev",
            supabaseUrl = "https://jitdzllkxfhlrxxvljhp.supabase.co",
            anonKey = "sb_publishable_lZSe_L4Wd0Sw01h25eixzQ_vLU7FPP8"
        )

        // Android emulator maps 10.0.2.2 to host machine's 127.0.0.1
        val LOCAL_EMULATOR = BackendConfig(
            site = "http://10.0.2.2:8801",
            supabaseUrl = "http://10.0.2.2:55421",
            anonKey = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZS1kZW1vIiwicm9sZSI6ImFub24iLCJleHAiOjE5ODM4MTI5OTZ9.CRXP1A7WOeoJeXxjNni43kdQwgnWNReilDMblYTn_I0"
        )

        // A phone on USB reaches the host through `adb reverse tcp:8801 tcp:8801; adb reverse tcp:55421 tcp:55421`.
        val LOCAL_DEVICE = LOCAL_EMULATOR.copy(
            site = "http://127.0.0.1:8801",
            supabaseUrl = "http://127.0.0.1:55421"
        )
    }
}
