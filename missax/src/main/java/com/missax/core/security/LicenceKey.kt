package com.missax.core.security

/**
 * Clé PUBLIQUE qui vérifie les licences signées par le serveur (ECDSA P-384, SPKI en base64).
 * Écrite par outils-admin/securite/generer_cle_licence.mjs ; la clé privée correspondante est
 * le secret MISSA_LICENCE_SIGNING_KEY (jamais dans le dépôt).
 *
 * Vide : les licences ne sont pas vérifiées (comportement des versions précédentes). Ne la
 * remplir qu'une fois le serveur déployé avec la clé privée (sinon les licences non signées
 * sont refusées et les appareils se bloquent au bout de 3 jours hors vérification).
 */
object LicenceKey {
    const val PUBLIC_KEY = ""
}
