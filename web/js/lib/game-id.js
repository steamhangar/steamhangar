/**
 * The one place of the web that knows how a Steam game id is spelled (WP
 * LP-5, ADR-0034 section 9).
 *
 * Every list, map, selection and data attribute is keyed by `game_id`, a
 * string such as `"steam:620"` that the server sends with each game. It is
 * opaque: compare it, store it, send it back, never take it apart. `appid`,
 * the number next to it, is for display texts, the Steam store, covers and
 * the oracle, and for the order of equal names.
 *
 * {@link steamGameId} is only for data that carries a bare app id because it
 * comes from a Steam function (owned games, `GET /v1/mapping`) or from one
 * of the number lists (`shared_with`), and for stored ids of older versions.
 */

/** @param {number} appid a Steam app id @returns {string} its game id */
export function steamGameId(appid) {
  return `steam:${appid}`;
}
