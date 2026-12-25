package dev.steamvault.app.ui.settings.logic

import dev.steamvault.app.PRODUCT_NAME
import dev.steamvault.app.net.error.VaultApiError
import dev.steamvault.app.net.model.AboutComponentOut
import dev.steamvault.app.net.model.AboutReleaseOut
import dev.steamvault.app.ui.clients.logic.compareReleaseVersions
import dev.steamvault.app.ui.clients.logic.isReleaseVersion

/**
 * Settings → About: presentation of `GET /v1/about` (WP VER-2; Android
 * parity in WP APP-FEAT-2; wording reworked in WP WEB-FIX-8 after user
 * feedback on rc9). Twin of web `web/js/lib/about-view.js`: same display
 * states, same rules, same words (`settings_about_*` in `strings.xml`,
 * pinned by `AboutCrossFrontendContractTest` here and by
 * `web/tests/about-android-twin.test.js` on the web side).
 *
 * The server is frozen (ADR-0016), so the friendlier vocabulary is decided
 * HERE from what the server already sends:
 *
 *  - The word "unknown" is never shown. A version/commit the component does
 *    not report is an em dash; the reason sits behind the row's (i) button.
 *    The server's generic `unknown` status means vault-api DID look and got
 *    a bad or unclear answer (a proxy that forwards a host it must refuse,
 *    an unreadable presence table, a late probe): a neutral CHECK whose
 *    (i) details are open by default, so the server's reason is in view.
 *    An unrecognised status word is CHECK too, never OK.
 *  - vault-core: the server's status is ALWAYS `unknown` (no network path,
 *    user decision "Weg A"). When its recorded version AND commit equal
 *    vault-api's (same answer), both come from the same release: OK. When
 *    they differ or cannot be compared: a neutral CHECK. Never recorded:
 *    NOT_REPORTED. See [aboutCoreComparison].
 *  - A release with an unchanged server only retags vault-core, vault-dns
 *    and vault-proxy, while vault-api is rebuilt every time (ADR-0031). The
 *    retagged images keep reporting the release they were built in, which is
 *    `release.components.server`: that version is the same release too, OK
 *    with its own note (WP ABOUT-CORE-RETAG-1).
 *  - vault-proxy: the server's `ok` (it answered and refused) becomes a
 *    neutral CHECK when its version or commit differs from vault-api's by
 *    the same rule (WP PROXY-VERSION-CHECK-1). Only a proven difference
 *    between two release builds counts, see [aboutProxyComparison].
 *  - vault-dns: always `unknown` (optional, never probed): N/A.
 *  - Any other status, and a status other than `unknown` for vault-core or
 *    vault-dns (a future server that probes them), is shown as sent.
 *  - `version`/`commit`: a value, `"invalid"` or `null`. `null` is the dash;
 *    `"invalid"` is shown as sent (a baked value outside the VER-1 grammar),
 *    never a fabricated version; versions are verbatim. A hex commit is
 *    shortened to 7 characters; anything else is shown as sent, never
 *    shortened into something that looks like a real id.
 *  - A server from before WP VER-2 has no `/v1/about` and answers `404`:
 *    [classifyAboutError] reads that as [AboutLoadFailure.TOO_OLD] ("server
 *    too old" note), anything else as an error.
 *
 * Pure: no Android/Compose dependency. Covered in `AboutPresentationTest`.
 */
enum class AboutStatus { OK, UNREACHABLE, NOT_IN_USE, UNKNOWN }

fun aboutStatusFor(wire: String?): AboutStatus = when (wire) {
    "ok" -> AboutStatus.OK
    "unreachable" -> AboutStatus.UNREACHABLE
    "not_in_use" -> AboutStatus.NOT_IN_USE
    else -> AboutStatus.UNKNOWN
}

/**
 * What the status cell shows (web `ABOUT_DISPLAY`). Only [UNREACHABLE] is a
 * fault (error colour); every other non-OK state is neutral.
 */
enum class AboutDisplayStatus { OK, UNREACHABLE, NOT_IN_USE, CHECK, NOT_REPORTED, NOT_APPLICABLE }

/** The display state for a server status without component rules (web
 * `ABOUT_STATUS`). */
fun aboutDisplayFor(status: AboutStatus): AboutDisplayStatus = when (status) {
    AboutStatus.OK -> AboutDisplayStatus.OK
    AboutStatus.UNREACHABLE -> AboutDisplayStatus.UNREACHABLE
    AboutStatus.NOT_IN_USE -> AboutDisplayStatus.NOT_IN_USE
    AboutStatus.UNKNOWN -> AboutDisplayStatus.CHECK
}

private val HEX_COMMIT = Regex("^[0-9a-fA-F]{8,64}$")

/** `null` = show the dash; a hex id of 8..64 characters is cut to 7;
 * anything else (including `"invalid"`) verbatim. */
fun aboutCommitText(commit: String?): String? {
    if (commit.isNullOrBlank()) return null
    return if (HEX_COMMIT.matches(commit)) commit.take(7) else commit
}

/** The components the UI knows a note for, by wire name. */
enum class AboutComponentKind(val wireName: String) {
    VAULT_API("vault-api"),
    VAULT_CORE("vault-core"),
    VAULT_RUNNER("vault-runner"),
    STEAMPREFILL("steamprefill"),
    VAULT_PROXY("vault-proxy"),
    VAULT_DNS("vault-dns"),
    ;

    companion object {
        fun fromWireName(name: String): AboutComponentKind? = entries.firstOrNull { it.wireName == name }
    }
}

/** vault-core's or vault-proxy's build against vault-api's (web
 * `coreComparison`, `proxyComparison`). */
enum class CoreComparison { SAME_RELEASE, SAME_COMPONENT, MISMATCH, NOT_COMPARABLE, NOT_REPORTED }

private fun comparable(value: String?): Boolean = !value.isNullOrEmpty() && value != "invalid"

/** The release in which the server images last changed (web
 * `serverComponentVersion`), or `null`: a server before 1c, a local build. */
fun aboutServerComponentVersion(release: AboutReleaseOut?): String? =
    release?.components?.firstOrNull { it.name == AboutReleaseComponent.SERVER.wireName }?.version
        ?.takeIf { isReleaseVersion(it) }

/**
 * [CoreComparison.SAME_RELEASE] needs version AND commit present, valid and
 * equal on both sides (commits compared case-insensitively); a missing or
 * `"invalid"` value on either side is [CoreComparison.NOT_COMPARABLE] -- a
 * "dev" build on both sides would otherwise read OK on the version alone.
 * No recorded version at all is [CoreComparison.NOT_REPORTED].
 * [CoreComparison.SAME_COMPONENT]: the reported version is the server
 * component's ([aboutServerComponentVersion]), and that is older than
 * vault-api's, so this release only retagged the image. Its commit is then
 * the older release's and has nothing to be compared with. When the server
 * component is as new as vault-api, the image was rebuilt and the commit
 * must match.
 */
fun aboutCoreComparison(
    core: AboutComponentOut,
    api: AboutComponentOut?,
    serverVersion: String? = null,
): CoreComparison {
    if (core.version.isNullOrEmpty()) return CoreComparison.NOT_REPORTED
    if (api == null || !listOf(core.version, core.commit, api.version, api.commit).all(::comparable)) {
        return CoreComparison.NOT_COMPARABLE
    }
    val same = core.version == api.version && core.commit.equals(api.commit, ignoreCase = true)
    if (same) return CoreComparison.SAME_RELEASE
    val retagged = core.version == serverVersion && compareReleaseVersions(serverVersion, api.version) == -1
    return if (retagged) CoreComparison.SAME_COMPONENT else CoreComparison.MISMATCH
}

/** [aboutCoreComparison], but a build that is not a release (`dev`,
 * `dev-<sha>`) on either side is [CoreComparison.NOT_COMPARABLE], so a local
 * build never reads as a mismatch (web `proxyComparison`). */
fun aboutProxyComparison(
    proxy: AboutComponentOut,
    api: AboutComponentOut?,
    serverVersion: String? = null,
): CoreComparison {
    val cmp = aboutCoreComparison(proxy, api, serverVersion)
    val releases = isReleaseVersion(proxy.version) && isReleaseVersion(api?.version)
    return if (cmp == CoreComparison.MISMATCH && !releases) CoreComparison.NOT_COMPARABLE else cmp
}

/** Which first (i) paragraph a row shows (web `COMPONENT_NOTES` /
 * `CORE_NOTES` / `PROXY_NOTES`); the UI maps each to a string resource. */
enum class AboutNote {
    VAULT_API,
    VAULT_CORE,
    CORE_SAME_RELEASE,
    CORE_SAME_COMPONENT,
    CORE_MISMATCH,
    CORE_NOT_COMPARABLE,
    CORE_NOT_REPORTED,
    VAULT_RUNNER,
    STEAMPREFILL,
    VAULT_PROXY,
    PROXY_SAME_COMPONENT,
    PROXY_MISMATCH,
    VAULT_DNS,
}

/** Everything one About row shows. [version]/[commit] `null` = the dash.
 * [status] is the server's word, [display] what the row shows. */
data class AboutRow(
    val name: String,
    val kind: AboutComponentKind?,
    val version: String?,
    val commit: String?,
    val status: AboutStatus,
    val display: AboutDisplayStatus,
    val note: AboutNote?,
    /** Add the "A dash means ..." paragraph (a dash is shown and the
     * component's own note does not already explain it). */
    val showDashNote: Boolean,
    val detail: String?,
) {
    /** Whether the row has anything behind its (i) button. */
    val hasInfo: Boolean get() = note != null || showDashNote || detail != null

    /** WP WEB-FIX-8 review: a CHECK row's details start open, so the reason
     * is never hidden behind the (i); every other row starts collapsed. */
    val infoOpenByDefault: Boolean get() = display == AboutDisplayStatus.CHECK
}

private fun noteFor(kind: AboutComponentKind?): AboutNote? = when (kind) {
    AboutComponentKind.VAULT_API -> AboutNote.VAULT_API
    AboutComponentKind.VAULT_CORE -> AboutNote.VAULT_CORE
    AboutComponentKind.VAULT_RUNNER -> AboutNote.VAULT_RUNNER
    AboutComponentKind.STEAMPREFILL -> AboutNote.STEAMPREFILL
    AboutComponentKind.VAULT_PROXY -> AboutNote.VAULT_PROXY
    AboutComponentKind.VAULT_DNS -> AboutNote.VAULT_DNS
    null -> null
}

/** `api` is vault-api's entry from the same answer and [serverVersion] the
 * server component's release (only vault-core's and vault-proxy's rows use
 * them). */
fun aboutRowFor(
    component: AboutComponentOut,
    api: AboutComponentOut? = null,
    serverVersion: String? = null,
): AboutRow {
    val kind = AboutComponentKind.fromWireName(component.name)
    val status = aboutStatusFor(component.status)
    var display = aboutDisplayFor(status)
    var note = noteFor(kind)
    if (component.status == "unknown" && kind == AboutComponentKind.VAULT_CORE) {
        when (aboutCoreComparison(component, api, serverVersion)) {
            CoreComparison.SAME_RELEASE -> { display = AboutDisplayStatus.OK; note = AboutNote.CORE_SAME_RELEASE }
            CoreComparison.SAME_COMPONENT -> { display = AboutDisplayStatus.OK; note = AboutNote.CORE_SAME_COMPONENT }
            CoreComparison.MISMATCH -> { display = AboutDisplayStatus.CHECK; note = AboutNote.CORE_MISMATCH }
            CoreComparison.NOT_COMPARABLE -> { display = AboutDisplayStatus.CHECK; note = AboutNote.CORE_NOT_COMPARABLE }
            CoreComparison.NOT_REPORTED -> { display = AboutDisplayStatus.NOT_REPORTED; note = AboutNote.CORE_NOT_REPORTED }
        }
    } else if (component.status == "ok" && kind == AboutComponentKind.VAULT_PROXY) {
        when (aboutProxyComparison(component, api, serverVersion)) {
            CoreComparison.SAME_COMPONENT -> note = AboutNote.PROXY_SAME_COMPONENT
            CoreComparison.MISMATCH -> { display = AboutDisplayStatus.CHECK; note = AboutNote.PROXY_MISMATCH }
            CoreComparison.SAME_RELEASE, CoreComparison.NOT_COMPARABLE, CoreComparison.NOT_REPORTED -> Unit
        }
    } else if (component.status == "unknown" && kind == AboutComponentKind.VAULT_DNS) {
        display = AboutDisplayStatus.NOT_APPLICABLE
    }
    val version = aboutVersionText(component.version)
    val commit = aboutCommitText(component.commit)
    // vault-proxy reports its version since WP PROXY-VERSION-1: a dash there
    // means an older proxy image and gets the dash note (web twin).
    val noteExplainsDash = kind == AboutComponentKind.STEAMPREFILL
    return AboutRow(
        name = component.name,
        kind = kind,
        version = version,
        commit = commit,
        status = status,
        display = display,
        note = note,
        showDashNote = (version == null || commit == null) && !noteExplainsDash,
        detail = component.detail?.takeIf { it.isNotBlank() },
    )
}

/** Every row of an answer, vault-core and vault-proxy compared against
 * vault-api's entry in the same list and the answer's `release` (web
 * `describeComponents`). */
fun aboutRowsFor(components: List<AboutComponentOut>, release: AboutReleaseOut? = null): List<AboutRow> {
    val api = components.firstOrNull { it.name == AboutComponentKind.VAULT_API.wireName }
    val serverVersion = aboutServerComponentVersion(release)
    return components.map { aboutRowFor(it, api, serverVersion) }
}

enum class AboutLoadFailure { TOO_OLD, ERROR }

/** `404` (no such route before WP VER-2) is "server too old", a note, not
 * an error. Everything else is an error. */
fun classifyAboutError(error: Throwable): AboutLoadFailure =
    if ((error as? VaultApiError)?.status == 404) AboutLoadFailure.TOO_OLD else AboutLoadFailure.ERROR

/**
 * The About version cell, verbatim like web WEB-FEAT-3's `about-view.js`
 * `versionCell`: `null`/blank -> `null` (the dash), anything else
 * -- `"invalid"`, `"dev"`, `"0.1.0"` -- exactly as the server sent it. The
 * "dev build" / "v" prefix rule belongs to the web rail footer only, which
 * this app does not have.
 */
fun aboutVersionText(version: String?): String? = version?.takeIf { it.isNotBlank() }

// ---------------------------------------------------------------------
// Product and component versions (WP RELEASE-SPLIT-1c, ADR-0031)
// ---------------------------------------------------------------------

/** The components of `release`, in the order the block lists them (web
 * `RELEASE_LABELS`); the UI maps each to `settings_about_release_*`. */
enum class AboutReleaseComponent(val wireName: String) {
    SERVER("server"),
    AGENT("agent"),
    APP("app"),
}

/** One component line. [unchangedSince] is the component's version when it
 * is older than the product (the UI then uses
 * `settings_about_release_unchanged`), else `null`. */
data class AboutReleaseRow(
    val component: AboutReleaseComponent,
    val version: String,
    val unchangedSince: String?,
)

/** The block above the component rows: the product line (`null` when the
 * product version is unknown) and the component lines. */
data class AboutReleaseView(
    val productLine: String?,
    val rows: List<AboutReleaseRow>,
)

/** The main line, web `productLine`: "SteamHangar 0.1.0-rc23". */
fun aboutProductLine(version: String): String = "$PRODUCT_NAME $version"

/**
 * Web `describeRelease`: `null` when there is nothing to show (a server
 * before 1c sends no `release`; a local build no component versions). Only
 * release versions are shown, in the fixed order server, agent, app;
 * "unchanged since" uses the natural version order
 * ([compareReleaseVersions]).
 */
fun aboutReleaseFor(release: AboutReleaseOut?): AboutReleaseView? {
    if (release == null) return null
    val product = release.version?.takeIf { isReleaseVersion(it) }
    val rows = AboutReleaseComponent.entries.mapNotNull { component ->
        val version = release.components.firstOrNull { it.name == component.wireName }?.version
            ?.takeIf { isReleaseVersion(it) } ?: return@mapNotNull null
        val since = if (product != null && compareReleaseVersions(version, product) == -1) version else null
        AboutReleaseRow(component, version, since)
    }
    if (rows.isEmpty()) return null
    return AboutReleaseView(product?.let(::aboutProductLine), rows)
}
