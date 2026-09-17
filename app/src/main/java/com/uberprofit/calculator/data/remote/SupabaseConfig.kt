package com.uberprofit.calculator.data.remote

data class SupabaseConfig(
    val supabaseUrl: String = "",
    val supabaseAnonKey: String = ""
) {
    val isConfigured: Boolean
        get() = supabaseUrl.isNotBlank() && supabaseAnonKey.isNotBlank()
}
