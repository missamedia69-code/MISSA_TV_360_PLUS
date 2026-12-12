# Pub MISSA X TV — motion design (v1)

- Calée sur la voix off « Pub Missa TV.wav » (36,5 s), transcrite mot à mot (assets/audio/pub.transcribe.json). Durée 38 s.
- Trois formats rendus : renders/missax-pub-16x9.mp4, -9x16.mp4, -1x1.mp4 (1080p, 30 i/s). Le 16:9 remplace site/assets/x/publicite.mp4 (+ affiche publicite.webp).
- Pour régénérer : `node build.mjs 16x9|9x16|1x1` puis `npx hyperframes render -o renders/<nom>.mp4`.
- Mesuré : -13,3 LUFS, crête -1,4 dBFS (son mesuré, pas écouté). Images clés vérifiées dans les trois formats.
- Pas de musique de fond : aucune source de musique disponible sur cette machine. À ajouter (piste de l'utilisateur ou banque libre de droits) sous la voix à ~0,14 de volume.
- « De moi ouf » dans la transcription a été lu comme « Deux mois offerts » (10 000/an = 2 mois gratuits par rapport à 12 x 1 000).
- Point faible : la séquence « Recherche » montre une zone de prévisualisation noire (capture TV Direct d'origine).
- Les écrans de l'appli contiennent des affiches de films et séries de tiers : risque de refus par la modération des pubs Meta.
