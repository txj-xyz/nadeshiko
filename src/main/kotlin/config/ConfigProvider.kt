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
     * Load the main configuration
     */
    fun load(path: String = "local.yaml"): Try<NadeshikoConfig, String> {
        val file = File(path)
        if (!file.exists()) return Try.Error("Config file does not exist")
        val rawConfig = mapper.readValue(file, RawConfig::class.java)
        return Try.Success(rawConfig.nadeshiko)
    }
}