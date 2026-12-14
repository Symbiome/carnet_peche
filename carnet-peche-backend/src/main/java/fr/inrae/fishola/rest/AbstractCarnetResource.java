package fr.inrae.fishola.rest;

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

import com.auth0.jwt.exceptions.TokenExpiredException;
import com.google.common.collect.Sets;
import fr.inrae.fishola.CarnetConfiguration;
import fr.inrae.fishola.database.AdminDao;
import fr.inrae.fishola.database.UsersDao;
import fr.inrae.fishola.entities.tables.pojos.FisholaAdmin;
import fr.inrae.fishola.exceptions.AccessDeniedException;
import fr.inrae.fishola.exceptions.NotAuthenticatedException;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.CookieParam;
import jakarta.ws.rs.core.NewCookie;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;
import org.jboss.logging.Logger;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static jakarta.transaction.Transactional.TxType.REQUIRED;
import static jakarta.ws.rs.core.Cookie.DEFAULT_VERSION;

@Transactional(REQUIRED)
public abstract class AbstractCarnetResource {

    public static final String USER_AUTHENTICATION_COOKIE_NAME = "X-Fishola-Token";

    public static final String ADMIN_AUTHENTICATION_COOKIE_NAME = "X-Fishola-Admin-Token";

    public static final Integer COOKIE_MAX_AGE = 7200;

    @Inject
    protected JwtHelper jwtHelper;

    @Inject
    protected UsersDao usersDao;

    @Inject
    protected AdminDao adminDao;

    @Inject
    protected CarnetConfiguration config;

    @Inject
    protected Logger log;

    @CookieParam(USER_AUTHENTICATION_COOKIE_NAME)
    protected String userToken;

    @CookieParam(ADMIN_AUTHENTICATION_COOKIE_NAME)
    protected String adminToken;

    protected NewCookie createUserTokenCookie(String token) {
        NewCookie result = newTokenCookie(USER_AUTHENTICATION_COOKIE_NAME, token, COOKIE_MAX_AGE);
        return result;
    }

    protected NewCookie dropUserTokenCookie() {
        NewCookie result = newTokenCookie(USER_AUTHENTICATION_COOKIE_NAME, "invalid-to-make-sure-logout", COOKIE_MAX_AGE);
        return result;
    }

    protected NewCookie createAdminTokenCookie(String token) {
        NewCookie result = newTokenCookie(ADMIN_AUTHENTICATION_COOKIE_NAME, token, COOKIE_MAX_AGE);
        return result;
    }

    protected NewCookie dropAdminTokenCookie() {
        NewCookie result = newTokenCookie(ADMIN_AUTHENTICATION_COOKIE_NAME, "invalid-to-make-sure-logout", COOKIE_MAX_AGE);
        return result;
    }

    private NewCookie newTokenCookie(String tokenName, String token, int maxAge) {
        NewCookie result = new NewCookie(
                tokenName,
                token,
                "/api",
                null,
                DEFAULT_VERSION,
                null,
                maxAge,
                null,
                true,
                true);
        return result;
    }

    /**
     * Vérifie le token contenu dans le cookie et tente un renouvellement le cas échéant. Le cookie utilisé est celui
     * injecté dans {@link AbstractCarnetResource#userToken} : X-Fishola-Token
     * @return L'identifiant de l'utilisateur et éventuellement le nouveau token s'il y a eu renouvellement
     */
    protected UserIdAndRenewal getUserIdOrRenew() {
        try {
            UUID userId = jwtHelper.verifyToken(userToken);
            // Now we have to check that the userId is valid
            if (!usersDao.isValidUserId(userId)) {
                throw new NotAuthenticatedException("Utilisateur inconnu");
            }
            UserIdAndRenewal result = UserIdAndRenewal.of(userId);
            return result;
        } catch (TokenExpiredException tee) {
            Optional<UserIdAndRenewal> renewal = tryTokenRenewal(userToken);
            if (renewal.isPresent()) {
                return renewal.get();
            } else {
                throw new NotAuthenticatedException("Token non renouvelable", tee);
            }
        } catch (RuntimeException re) {
            throw new NotAuthenticatedException("Token invalide", re);
        }
    }

    /**
     * Dans le cas d'un token expiré on tente de le renouveller
     * @param token le token expiré
     * @return le résultat de la tentative. Optional.empty() si le renouvellement a échoué.
     */
    protected Optional<UserIdAndRenewal> tryTokenRenewal(String token) {
        try {
            UUID userId = jwtHelper.verifyExpiredToken(token);
            boolean isValid = usersDao.isValidUserId(userId);
            if (isValid) {
                if (this.log.isInfoEnabled()) {
                    this.log.infof("Renouvellement automatique du token JWT pour l'utilisateur %s", userId);
                }
                String newToken = jwtHelper.createUserToken(userId);
                UserIdAndRenewal result = UserIdAndRenewal.of(userId, newToken);
                return Optional.of(result);
            } else {
                return Optional.empty();
            }
        } catch (Exception eee) {
            this.log.warn("Le renouvellement de Token n'est pas possible", eee);
            return Optional.empty();
        }
    }

    /** Tout compte staff authentifié (administrateur OU opérateur). */
    protected FisholaAdmin checkIsStaff() throws NotAuthenticatedException, AccessDeniedException {
        if (adminToken == null) {
            throw new NotAuthenticatedException("Il faut d'abord s'authentifier");
        }
        boolean validToken = jwtHelper.isValidToken(adminToken);
        AccessDeniedException.check(validToken, "Accès refusé");
        UUID adminId = jwtHelper.verifyToken(adminToken);
        Optional<FisholaAdmin> byId = adminDao.findById(adminId);
        if (byId.isEmpty()) {
            AccessDeniedException.throwNew("Admin invalide");
        }
        return byId.get();
    }

    /**
     * Administrateur uniquement : rejette les opérateurs (default-deny). Tous les endpoints
     * d'administration (référentiels, éditorial, métriques, journal, utilisateurs…) passent
     * par ici, ce qui cantonne le rôle opérateur à la saisie/import ; les endpoints ouverts
     * à l'opérateur utilisent explicitement {@link #checkIsStaff()}.
     */
    protected FisholaAdmin checkIsAdmin() throws NotAuthenticatedException, AccessDeniedException {
        FisholaAdmin admin = checkIsStaff();
        if (Boolean.TRUE.equals(admin.getIsOperator())) {
            AccessDeniedException.throwNew("Action réservée aux administrateurs");
        }
        return admin;
    }

    /**
     * Gestion des comptes (création, suppression, changement de rôle, #376) :
     * administrateur national, ou administrateur départemental ayant le droit de
     * gestion des comptes ({@code can_create_admin}). Le périmètre du compte visé reste
     * à contrôler par l'appelant.
     *
     * @return le compte connecté
     */
    protected FisholaAdmin checkCanManageAccounts() throws NotAuthenticatedException, AccessDeniedException {
        FisholaAdmin admin = checkIsAdmin();
        if (!Boolean.TRUE.equals(admin.getIsNationalAdmin()) && !Boolean.TRUE.equals(admin.getCanCreateAdmin())) {
            AccessDeniedException.throwNew("Action réservée aux administrateurs gérant les comptes");
        }
        return admin;
    }

    /**
     * Administrateur NATIONAL uniquement. Réservé aux portées qui ne se cloisonnent pas
     * par périmètre : référentiels nationaux, documentation/éditorial, comptes pêcheurs,
     * consultation des sorties et journal d'audit. Sans cette garde, un administrateur
     * régional atteindrait ces actions par l'API alors que son menu les masque.
     *
     * <p>Les écrans bornés au périmètre (paramétrage par plan d'eau, actualités
     * régionales) restent ouverts au régional via {@link #checkIsAdmin()}.
     */
    protected FisholaAdmin checkIsNationalAdmin() throws NotAuthenticatedException, AccessDeniedException {
        FisholaAdmin admin = checkIsAdmin();
        if (!Boolean.TRUE.equals(admin.getIsNationalAdmin())) {
            AccessDeniedException.throwNew("Action réservée aux administrateurs nationaux");
        }
        return admin;
    }

    /**
     * Code département fictif, présent dans aucune donnée : périmètre d'un compte non national
     * sans département, pour qu'il ne voie rien au lieu de tout (#188).
     */
    protected static final String NO_DEPARTMENT_PERIMETER = "-";

    /**
     * Codes département du périmètre du staff connecté (admin régional OU opérateur).
     * Ensemble <b>vide = national</b> : aucun filtre, voit tout. Un ensemble non vide
     * borne toute lecture/écriture aux départements listés (#159). Un compte non national
     * sans département reçoit {@link #NO_DEPARTMENT_PERIMETER} et ne voit rien (#188).
     */
    protected Set<String> getAllowedAdminDepartments() {
        if (adminToken == null) {
            return Sets.newLinkedHashSet();
        }
        try {
            FisholaAdmin currentAdmin = this.checkIsStaff();
            if (currentAdmin.getIsNationalAdmin()) {
                return Sets.newLinkedHashSet();
            }
            Set<String> departments = adminDao.getAllowedDepartments(currentAdmin.getId());
            return departments.isEmpty() ? Sets.newLinkedHashSet(Set.of(NO_DEPARTMENT_PERIMETER)) : departments;
        } catch (NotAuthenticatedException | AccessDeniedException e) {
            return Sets.newLinkedHashSet();
        }
    }

    protected StreamingOutput wrapAsStreamingOutput(byte[] array) {
        return output -> {
            output.write(array);
            output.flush();
        };
    }

    protected Response noContent(UserIdAndRenewal userIdAndRenewal) {
        Response.ResponseBuilder responseBuilder = Response.noContent();
        Response result = buildResponse(responseBuilder, userIdAndRenewal);
        return result;
    }

    protected Response wrapEntity(Object entity, UserIdAndRenewal userIdAndRenewal) {
        Response.ResponseBuilder responseBuilder = Response.ok(entity);
        Response result = buildResponse(responseBuilder, userIdAndRenewal);
        return result;
    }

    protected Response buildResponse(Response.ResponseBuilder responseBuilder, UserIdAndRenewal userIdAndRenewal) {
        Optional<NewCookie> newCookie = userIdAndRenewal.renewalToken()
                .map(this::createUserTokenCookie);
        if (newCookie.isPresent()) {
            // Cannot use cookie() method as SameSite is not yet supported in NewCookie (but is planned to be soon)
            responseBuilder = responseBuilder.header("Set-Cookie", newCookie.get()+";SameSite=None");
        }
        Response result = responseBuilder.build();
        return result;
    }

}
