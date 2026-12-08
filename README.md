# Prono IA — conseils paris sportifs (foot & basket), Android

Appli perso qui, toutes les X heures (48 h par défaut, réglable ou désactivable) ou sur bouton :

1. **récupère les vraies cotes** de dizaines de bookmakers (The Odds API, gratuit) et calcule la probabilité « juste » du marché, pondérée vers **Pinnacle** (le bookmaker de référence des parieurs pros : ses cotes reflètent l'argent « sharp ») ;
2. envoie les paris les plus prometteurs à **Claude avec recherche web** : blessés, suspendus, compos, forme, stats domicile/extérieur, confrontations, fatigue (back-to-back NBA), avis de pronostiqueurs/tipsters ;
3. **classe avec des règles strictes codées dans l'appli** (pas laissées à l'IA) :

| Catégorie | Règle |
|---|---|
| 👑 Confiance suprême | proba retenue ≥ 85 % (88 % en mode prudent), IA ≥ 85 %, marché ≥ 80 %, données « high », aucun signal d'alerte, cotes réelles obligatoires. Max 1. Souvent absente : c'est voulu. |
| 🟢 Confiance | proba retenue ≥ 72 % (75 %), pas d'alerte. Max 3 |
| 🟡 Semi-confiance | proba retenue ≥ 58 % (61 %). Max 4 |
| 🔗 Combiné sécurisé | 2-3 paris Confiance de matchs différents, proba combinée ≥ 65 % |
| 💎 Value bet | cote < 3, la cote paie plus que la proba retenue (espérance ≥ +5 %) |
| 🐷 Cote de porc | cote ≥ 3.00, ≥ 30 % de chances, espérance ≥ +5 % |

« Proba retenue » = mélange de l'analyse de l'IA et de la proba du marché. L'IA décide elle-même, match par match, de ce qui est pertinent (absences, enjeu, fatigue, contexte, dynamique…), à partir de ses recherches web. Plus les données trouvées sont solides, plus son avis pèse : 70 % si « high », 50 % si « medium ». Si l'IA n'a rien pu vérifier (« low »), le pari n'est pas conseillé. Un pari à cote 2.00 peut donc sortir en Semi-confiance ou en Value bet si l'analyse le justifie.

Autres fonctions : historique, saisie ✅/❌ des résultats et **bilan par catégorie** (taux réel vs attendu, ROI), suivi de la dépense IA, budget mensuel plafonné, notifications.

> ⚠️ Aucun pari n'est sûr à 100 %, même en Confiance suprême. Le marché des paris est très efficace : l'appli aide à trier et à éviter les mauvais paris, elle ne garantit pas un gain. Utilise l'onglet Bilan pour vérifier sur la durée si les catégories tiennent leurs promesses.

---

## 1. Obtenir l'APK (sans rien installer sur ton PC)

Le build se fait gratuitement sur GitHub :

1. Crée un compte sur github.com si tu n'en as pas, puis un **dépôt privé** (ex. `prono-ia`).
2. Envoie tout le contenu de ce dossier `PronoIA` dans le dépôt (bouton *Add file → Upload files*, glisse-dépose le contenu du dossier, y compris le dossier caché `.github`, puis *Commit*).
   - Si le dossier `.github` ne passe pas en glisser-déposer, crée le fichier à la main : *Add file → Create new file*, nom `.github/workflows/build-apk.yml`, colle le contenu du fichier.
3. Onglet **Actions** : le build « Build APK » se lance tout seul (~5-8 min).
4. Une fois vert, onglet **Releases** (page d'accueil du dépôt, colonne de droite) → télécharge `PronoIA.apk` **depuis ton téléphone**.
5. Ouvre le fichier → Android demande d'autoriser l'installation d'applis inconnues pour ton navigateur → accepte → Installer.

Alternative : Android Studio → *Open* le dossier `PronoIA` → *Build → Build APK(s)*.

## 2. Clés API (à mettre dans Réglages)

**The Odds API — gratuit**
- the-odds-api.com → *Get API key* → offre **Starter gratuite (500 crédits/mois)**, la clé arrive par mail.
- 1 analyse = 2 crédits par compétition cochée. Avec 7 compétitions toutes les 48 h ≈ 210 crédits/mois → large.

**Anthropic (Claude) — payant à l'usage, c'est là que vont tes 5 €**
- console.anthropic.com → crée un compte → *Billing* → ajoute **5 $** de crédits (minimum) → *API keys* → *Create key*.
- Coût estimé par analyse (5 recherches web max par défaut) :
  - Haiku 5.5 : ~0,05-0,10 $ → **~50-100 analyses** avec 5 $
  - **Sonnet 5.5 (par défaut)** : ~0,15-0,25 $ → **~20-30 analyses**, soit ~1 à 2 mois à une analyse auto toutes les 48 h
  - Opus 5.5 : ~0,30-0,45 $
- Le coût réel de chaque analyse s'affiche dans l'appli, et le **budget mensuel** (4 $ par défaut) coupe les analyses automatiques s'il est atteint.
- Conseil pour tes tests : commence en Sonnet, lance 2-3 analyses manuelles, regarde le coût affiché, puis ajuste (modèle, nombre de recherches, nombre de compétitions).

Les clés restent uniquement sur ton téléphone.

## 3. Réglages disponibles

- Analyse automatique on/off et intervalle (6 h → 7 jours, par pas de 6 h)
- Fenêtre de matchs analysés (12 h → 120 h)
- Compétitions : Ligue 1, Ligue 2, Premier League, Liga, Serie A, Bundesliga, LDC, Ligue Europa, NBA, Euroleague
- Modèle IA, nombre max de recherches web, budget mensuel, mode prudent, notifications

## 4. Bon à savoir

- Android peut retarder un peu les tâches automatiques (économie de batterie). Pour plus de régularité : Paramètres Android → Applis → Prono IA → Batterie → *Sans restriction*.
- Mises à jour : renvoie les fichiers modifiés sur GitHub → nouvelle Release → installe par-dessus.
- Structure du code : `engine/OddsClient.kt` (cotes), `engine/ClaudeAnalyst.kt` (recherche IA + prompt), `engine/Categorizer.kt` (règles et seuils), `work/AnalysisWorker.kt` (planification), `ui/` (écrans).

Jeu responsable : Joueurs Info Service — 09 74 75 13 13 (appel non surtaxé).
