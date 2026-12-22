# Citizen Journal

Journal du royaume pour le serveur Citizen (NeoForge 21.1.215, Minecraft 1.21.1).

## Fonctionnement
- Une entreprise Citizen Economy avec l'emblème **JOU** est un journal.
- Ses membres écrivent des articles : titre, chapeau, rubrique, paragraphes, images importées depuis le PC, interviews (question / réponse).
- Les employés proposent, le patron ou le gérant publie (option `publicationParEmployes`).
- À la publication : kiosque en jeu (`/journal`), annonce cliquable dans le chat, message sur Discord avec les images.
- Chaque membre Discord qui réagit sous l'article rapporte `ecusParReaction` écus (100 par défaut) au compte pro du journal, une fois par membre et par article.
- Chaque joueur qui ouvre un article en jeu rapporte `ecusParLecture` écus (25 par défaut) au compte pro du journal, une fois par joueur et par article (les membres du journal ne comptent pas).

## Accès
- Menu Citizen Economy : « Journal du royaume » (kiosque) et, dans l'entreprise, « Rédaction du journal ».
- `/journal`, `/journal lire <n°>`.
- Administration : `/cjournal reload`, `/cjournal statut`.

## Configuration (`config/citizenjournal.json`)
- `idSalonJournal` : salon Discord des articles (obligatoire pour Discord).
- `tokenBot` : vide = bot de Citizen Discord.
- `idRoleMention`, `ecusParReaction`, `ecusParLecture`, `plafondEcusParArticle`, `joursSuiviReactions`, `emojiAuto`, `couleurEmbed`, `maxImagesParArticle`…

Droits du bot dans le salon : voir le salon, envoyer des messages, intégrer des liens, joindre des fichiers, ajouter des réactions, lire l'historique, mentionner les rôles (si `idRoleMention`).

Nécessite Citizen Economy 0.2.5 ou plus pour la rédaction et les gains.
