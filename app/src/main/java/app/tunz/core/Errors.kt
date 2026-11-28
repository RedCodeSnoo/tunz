package app.tunz.core

import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PaidContentException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Exception dont le message est déjà lisible par l'utilisateur. */
class UserFacingException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Traduit n'importe quelle erreur en message clair, en français. */
object ErrorMessages {
    private const val NO_NETWORK = "Pas de connexion Internet. Vérifie ton réseau puis réessaie."
    private const val BOT = "YouTube bloque temporairement les requêtes (« confirme que tu n'es pas un robot »). Réessaie plus tard ou mets à jour yt-dlp dans les Paramètres."

    fun from(t: Throwable?): String {
        if (t == null) return "Erreur inconnue."
        if (t is UserFacingException) return t.message ?: "Erreur."
        var cur: Throwable? = t
        while (cur != null) {
            when (cur) {
                is UnknownHostException, is ConnectException -> return NO_NETWORK
                is SocketTimeoutException, is InterruptedIOException -> return "Le réseau est trop lent ou a été coupé. Réessaie."
                is SSLException -> return "Connexion sécurisée impossible. Vérifie ton réseau."
                is SignInConfirmNotBotException, is ReCaptchaException -> return BOT
                is AgeRestrictedContentException -> return "Vidéo soumise à une limite d'âge : impossible de la lire sans compte."
                is GeographicRestrictionException -> return "Cette vidéo n'est pas disponible dans ton pays."
                is PrivateContentException -> return "Cette vidéo est privée."
                is PaidContentException -> return "Contenu payant : non pris en charge."
                is ContentNotAvailableException -> return "Cette vidéo n'est plus disponible."
                is FileNotFoundException -> return "Fichier introuvable sur le téléphone."
                is SecurityException -> return "Accès au fichier refusé par Android."
            }
            cur = cur.cause
        }
        return fromText(t.message) ?: when (t) {
            is IOException -> "Erreur réseau ou de fichier. Réessaie."
            else -> "Une erreur est survenue : ${t.message?.lineSequence()?.firstOrNull()?.take(140) ?: t.javaClass.simpleName}"
        }
    }

    /** Analyse la sortie d'erreur de yt-dlp. */
    fun fromText(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val s = text.lowercase()
        return when {
            "sign in to confirm" in s || "not a bot" in s -> BOT
            "unable to download webpage" in s && ("getaddrinfo" in s || "name resolution" in s || "network is unreachable" in s) -> NO_NETWORK
            "failed to resolve" in s || "temporary failure in name resolution" in s || "no address associated" in s -> NO_NETWORK
            "http error 403" in s || "403: forbidden" in s -> "YouTube a refusé l'accès (erreur 403). Mets à jour yt-dlp dans les Paramètres puis réessaie."
            "http error 429" in s || "too many requests" in s -> "Trop de requêtes envoyées à YouTube. Patiente quelques minutes puis réessaie."
            "private video" in s -> "Cette vidéo est privée."
            "video unavailable" in s || "this video is not available" in s -> "Cette vidéo n'est pas disponible."
            "age" in s && "restrict" in s || "confirm your age" in s -> "Vidéo soumise à une limite d'âge : impossible de la télécharger sans compte."
            "copyright" in s -> "Vidéo bloquée pour des raisons de droits d'auteur."
            "javascript runtime" in s || "challenge" in s && "solv" in s -> "yt-dlp n'arrive pas à résoudre le défi JavaScript de YouTube. Mets à jour yt-dlp dans les Paramètres."
            "requested format is not available" in s -> "Aucun format audio disponible pour cette vidéo. Mets à jour yt-dlp puis réessaie."
            "no space left" in s -> "Plus assez d'espace de stockage sur le téléphone."
            "timed out" in s || "connection reset" in s || "connection aborted" in s -> "La connexion a été interrompue. Réessaie."
            else -> null
        }
    }

    /** Dernière ligne utile de la sortie de yt-dlp (pour le détail). */
    fun lastErrorLine(text: String?): String? =
        text?.lineSequence()?.map { it.trim() }?.lastOrNull { it.startsWith("ERROR") }?.removePrefix("ERROR:")?.trim()?.take(200)
}
