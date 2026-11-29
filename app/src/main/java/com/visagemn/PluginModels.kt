package com.visagemn

data class PluginCommand(val id: String, val label: String)
data class PluginRecord(
    val id: String,
    val name: String,
    val version: String,
    val main: String,
    val script: String,
    val enabled: Boolean,
    val permissions: Set<String> = emptySet()
)
