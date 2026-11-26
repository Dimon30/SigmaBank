package ru.smartcredit.api.auth

import ru.smartcredit.fns.RegistryExtract

internal data class PreparedRegistration(val request: RegistrationRequest, val extract: RegistryExtract, val login: String, val email: String)
