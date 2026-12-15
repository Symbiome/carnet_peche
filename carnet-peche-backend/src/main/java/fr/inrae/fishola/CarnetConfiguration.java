package fr.inrae.fishola;

/*-
 * #%L
 * Carnet de pêche :: Backend
 * %%
 * Copyright (C) 2019 - 2021 INRAE - UMR CARRTEL
 * %%
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * 
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 * 
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 * #L%
 */

import fr.inrae.fishola.exceptions.CarnetTechnicalException;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.SmallRyeConfig;
import io.smallrye.config.WithDefault;
import jakarta.servlet.http.HttpServletRequest;
import java.io.File;
import java.util.List;
import java.util.Optional;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.eclipse.microprofile.config.ConfigProvider;
@ConfigMapping(prefix = "fishola")
public interface CarnetConfiguration {

    String version();

    String gitRevision();

    default String getFullVersion() {
        String result = String.format("%s (%s)", version(), gitRevision());
        return result;
    }

    String buildDate();

    default String getActiveProfile() {
        return ConfigProvider.getConfig().unwrap(SmallRyeConfig.class).getProfiles().getFirst();
    }

    default boolean isDevMode() {
        String activeProfile = this.getActiveProfile();
        boolean result = "dev".equals(activeProfile);
        return result;
    }

    @WithDefault("12")
    int passwordHashCost();

    String jwtSecret();

    @WithDefault("24")
    int jwtLifetimeHours();

    @WithDefault("168") // Renouvellement accepté pendant 7j (168=7*24) après expiration
    int jwtRenewalHours();

    // Le pêcheur peut modifier une sortie pendant un an après sa création.
    @WithDefault("8760")
    int tripModifiableHours();

    // Le pêcheur peut supprimer une sortie pendant 30 jours après sa création ; au-delà, la suppression est refusée.
    @WithDefault("720")
    int tripDeletableHours();

    // Sortie de plusieurs jours (#237) : durée au-delà de laquelle les formulaires
    // demandent confirmation à la saisie.
    @WithDefault("7")
    int maxPlausibleTripDays();

    @WithDefault("168") // Délai avant que les sorties soient disponibles dans le fichier d'export. En théorie ce chiffre doit être le même que #getTripModifiableHours()
    int exportSafeHours();

    Optional<String> backendBaseUrl();

    Optional<String> backendDeeplinkSafeBaseUrl();

    // Délai en heure à attendre entre deux envois de notification d'actualité
    // Au moment du check, un unique courriel regroupant toutes les nouvelles actualités publiques est envoyé
    @WithDefault("168")
    int newsMailSendingDelayHours();

    // Buffer (mètres) autour des départements d'un compte staff : il gère tout
    // milieu intersectant ses départements élargis de cette distance (#231).
    @WithDefault("1000")
    double staffPerimeterBufferM();
    // Statistiques pêcheur (#210) : CPUE d'une espèce affichée à partir de ce
    // nombre de prises de l'espèce.
    @WithDefault("10")
    int cpueMinCatches();

    // Statistiques pêcheur (#210) : part de contribution au secteur affichée
    // seulement à partir de ce nombre de pêcheurs distincts sur le secteur (RGPD).
    @WithDefault("5")
    int sectorContributionMinAnglers();

    // Page « Mes statistiques » : un milieu est « peu documenté » tant qu'il
    // compte au plus ce nombre de sorties, tous pêcheurs confondus.
    @WithDefault("10")
    int sparselyDocumentedMaxTrips();

    default String computeBackendBaseUrl(HttpServletRequest httpServletRequest) {
        Optional<String> backendBaseUrl = backendBaseUrl();
        String result;
        if (backendBaseUrl.isPresent()) { // Ne pas utiliser de lambda sinon ça plante au démarrage
            result = backendBaseUrl.get();
        } else {
            String requestUrl = httpServletRequest.getRequestURL().toString();
            String requestUri = httpServletRequest.getRequestURI();
            int index = requestUrl.indexOf(requestUri);
            if (index != -1) {
                result = requestUrl.substring(0, index);
                Log log = LogFactory.getLog(CarnetConfiguration.class);
                if (log.isDebugEnabled()) {
                    log.debug(String.format("No 'BackendBaseUrl' in conf, computed is: %s", result));
                }
            } else {
                throw new CarnetTechnicalException("Unable to compute backendBaseUrl", null);
            }
        }
        return result;
    }

    default String getApiUrl(String path, HttpServletRequest httpServletRequest) {
        String backendBaseUrl = computeBackendBaseUrl(httpServletRequest);
        String result = String.format("%s%s", backendBaseUrl, path);
        return result;
    }

    default String getDeeplinkSafeApiUrl(String path, HttpServletRequest httpServletRequest) {
        Optional<String> deeplinkSafeBaseUrl = backendDeeplinkSafeBaseUrl();
        if (deeplinkSafeBaseUrl.isPresent()) {
            String result = String.format("%s%s", deeplinkSafeBaseUrl.get(), path);
            return result;
        } else {
            return getApiUrl(path, httpServletRequest);
        }
    }

    @WithDefault("true")
    boolean asyncEmails();

    @WithDefault("60")
    int asyncEmailsRetentionMinutes();

    @WithDefault("30s")
    // Utilisé directement par MailService#sendPendingEmails()
    String asyncEmailsEvery();

    /**
     * Par défaut la qualité semble être de ~0.74.
     * Pour une qualité équivalent mettre 0.98.
     * .90 pourrait être un bon compromis.
     */
    @WithDefault(".90f")
    float rawImageQuality();

    @WithDefault("/tmp/fishola-pictures")
    String picturesPreviewFolderPath();

    default File getPicturesPreviewFolder() {
        File result = new File(picturesPreviewFolderPath());
        Log log = LogFactory.getLog(CarnetConfiguration.class);
        if (result.mkdirs() && log.isInfoEnabled()) {
            log.info("Création du dossier de stockage des previews : " + result.getAbsolutePath());
        }
        return result;
    }

    String feedbackMailTo();

    @WithDefault("false")
    boolean autoVerifyAccounts();

    @WithDefault("24")
    long keyFiguresTimeoutHours();

    @WithDefault("true")
    boolean dashboardOnlyCurrentYear();

    @WithDefault("15")
    long globalDashboardTimeoutMinutes();

    @WithDefault("400")
    long globalDashboardCacheSize();

    /**
     * Mode bêta-testeurs (#192), actif en production seulement : l'administrateur
     * national ouvre ou ferme l'inscription libre et importe les comptes par CSV.
     * Inactif, l'inscription libre reste toujours ouverte.
     * Variable d'environnement : FISHOLA_BETA_TESTERS_MODE.
     */
    @WithDefault("false")
    boolean betaTestersMode();

    /**
     * Inscription à la newsletter (#313) : nombre de demandes acceptées par
     * adresse IP et par heure, contre le spam du formulaire public.
     */
    @WithDefault("5")
    int newsletterSubscriptionsPerIpPerHour();

    /**
     * Administrateurs nationaux créés au démarrage s'ils n'existent pas encore,
     * au format « email:motdepasse », séparés par des virgules (#192). Un compte
     * existant n'est jamais modifié. Variable d'environnement :
     * FISHOLA_DEFAULT_NATIONAL_ADMINS, générée par Ansible depuis le vault.
     */
    Optional<List<String>> defaultNationalAdmins();
}
