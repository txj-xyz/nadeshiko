package util

import dev.kord.common.entity.Snowflake

private fun Long.toSnowflake(): Snowflake {
    return Snowflake(this)
}