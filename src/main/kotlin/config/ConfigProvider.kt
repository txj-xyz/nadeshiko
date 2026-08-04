package config

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import util.Try
import java.io.File

object ConfigProvider {
    private val mapper = ObjectMapper(YAMLFactory()).apply {
        configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
        findAndRegisterModules()
    }

    /**
     * Load the main configuration.
     *
     * `devMode` itself lives inside the config file, so it can't be used to pick which
     * file to load — that decision is made beforehand via the `NADESHIKO_DEV_MODE` env
     * var. When set to `true`, `local.dev.yaml` is used. Otherwise `local.prod.yaml` is
     * used if present, falling back to `local.yaml` for backwards compatibility. When
     * the env var is set at all, it also overrides the config file's own `devMode`
     * value, so the env var is the single source of truth when present.
     *
     * Pass [path] explicitly to bypass this resolution (e.g. in tests).
     */
    fun load(path: String = resolveDefaultPath()): Try<NadeshikoConfig, String> {
        val file = File(path)
        if (!file.exists()) return Try.Error("Config file does not exist: $path")
        val rawConfig = mapper.readValue(file, RawConfig::class.java)
        val config = envDevMode()?.let { rawConfig.nadeshiko.copy(devMode = it) } ?: rawConfig.nadeshiko
        return Try.Success(config)
    }

    private fun envDevMode(): Boolean? = System.getenv("NADESHIKO_DEV_MODE")?.toBooleanStrictOrNull()

    private fun resolveDefaultPath(): String {
        if (envDevMode() == true) return "local.dev.yaml"
        return when {
            File("local.prod.yaml").exists() -> "local.prod.yaml"
            File("local.yaml").exists() -> "local.yaml"
            File("local.dev.yaml").exists() -> "local.dev.yaml"
            else -> "local.yaml" // nothing exists — keep this as the reported path for the error message
        }
    }
}