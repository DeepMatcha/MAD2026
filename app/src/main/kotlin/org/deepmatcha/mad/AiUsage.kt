package org.deepmatcha.mad

internal enum class AiMode { DEVICE, SERVER, SCHOOL, COMPARE, CRAWL }

internal enum class SummaryProvider(val mode: AiMode) { DEVICE(AiMode.DEVICE), SERVER(AiMode.SERVER) }

internal data class AiUsage(
    val enabled: Boolean = true,
    val provider: SummaryProvider = SummaryProvider.DEVICE,
    val advancedMode: AiMode = provider.mode,
) {
    val activeProvider get() = provider.takeIf { enabled }

    fun select(mode: AiMode): AiUsage {
        val provider = SummaryProvider.entries.firstOrNull { it.mode == mode } ?: this.provider
        return copy(provider = provider, advancedMode = mode)
    }

    companion object {
        const val ENABLED_KEY = "ai_enabled"
        const val PROVIDER_KEY = "summary_provider"
        const val ADVANCED_MODE_KEY = "advanced_ai_mode"

        fun restore(values: Map<String, *>): AiUsage {
            // Before the provider was saved, an automatic server approval was the only explicit preference.
            val stored = values[PROVIDER_KEY]
            val provider = if (stored == null && values.keys.any { it.startsWith("server:") }) SummaryProvider.SERVER
                else SummaryProvider.entries.find { it.name == stored } ?: SummaryProvider.DEVICE
            val enabled = (values[ENABLED_KEY] as? Boolean ?: true) && (stored == null || stored == provider.name)
            val tool = AiMode.entries.find { it.name == values[ADVANCED_MODE_KEY] }
            val advanced = tool?.takeIf { it != AiMode.DEVICE && it != AiMode.SERVER } ?: provider.mode
            return AiUsage(enabled, provider, advanced)
        }
    }
}
