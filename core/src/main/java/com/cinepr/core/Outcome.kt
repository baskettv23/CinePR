package com.cinepr.core

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** Resultado de una operación: valor, o un mensaje listo para mostrar. */
sealed interface Outcome<out T> {
    data class Ok<T>(val value: T) : Outcome<T>
    data class Err(val message: String) : Outcome<Nothing>
}

fun <T> Outcome<T>.getOrNull(): T? = (this as? Outcome.Ok)?.value

/** Error cuyo mensaje ya está escrito para la persona que usa la app. */
class UserFacingException(message: String) : Exception(message)

suspend fun <T> outcome(block: suspend () -> T): Outcome<T> = try {
    Outcome.Ok(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Outcome.Err(friendlyMessage(e))
}

/**
 * Traduce una excepción. No se usa e.message en los errores de red porque puede llevar
 * la URL completa, y algunas URL (OMDb, TorBox, addons) contienen la clave.
 */
fun friendlyMessage(e: Throwable): String = when (e) {
    is UserFacingException -> e.message ?: tr("Error", "Error")
    is HttpException -> httpMessage(e.code())
    is UnknownHostException -> tr("Sin conexión, o el servidor no existe", "No connection, or the server doesn't exist")
    is SocketTimeoutException -> tr("El servidor tardó demasiado en responder", "The server took too long to respond")
    is SerializationException -> tr("El servidor respondió algo que CinePR no entiende", "The server sent a response CinePR can't read")
    is IOException -> tr("Falló la conexión. Vuelve a intentarlo", "The connection failed. Try again")
    is IllegalArgumentException -> tr("La dirección no es válida", "The address isn't valid")
    else -> tr("Algo falló (${e.javaClass.simpleName})", "Something failed (${e.javaClass.simpleName})")
}

fun httpMessage(code: Int): String = when (code) {
    401, 403 -> tr("La clave no es válida o no tiene permiso ($code)", "The key is invalid or lacks permission ($code)")
    404 -> tr("No se encontró (404)", "Not found (404)")
    429 -> tr("Demasiadas peticiones. Espera un minuto (429)", "Too many requests. Wait a minute (429)")
    451 -> tr("Contenido bloqueado por motivos legales (451)", "Content blocked for legal reasons (451)")
    in 500..599 -> tr("El servidor tiene problemas ($code)", "The server is having problems ($code)")
    else -> tr("El servidor respondió con error $code", "The server responded with error $code")
}
