package fr.inrae.fishola.rest.security.admin;

/*-
 * #%L
 * Carnet de pêche :: Backend
 * %%
 * Copyright (C) 2019 - 2025 INRAE - UMR CARRTEL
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

import com.auth0.jwt.exceptions.JWTDecodeException;
import com.google.common.base.Preconditions;
import fr.inrae.fishola.entities.tables.pojos.FisholaAdmin;
import fr.inrae.fishola.rest.audit.Audited;
import fr.inrae.fishola.rest.department.Departments;
import fr.inrae.fishola.exceptions.CarnetTechnicalException;
import fr.inrae.fishola.mails.CarnetMail;
import fr.inrae.fishola.mails.ImmutableCarnetMail;
import fr.inrae.fishola.rest.security.AbstractSecurityCarnetResource;
import fr.inrae.fishola.rest.security.AccountInvitationService;
import fr.inrae.fishola.rest.security.AdminProfileForAdmin;
import fr.inrae.fishola.rest.security.LoginBean;
import fr.inrae.fishola.rest.security.RegistrationPolicy;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.NewCookie;
import jakarta.ws.rs.core.Response;
import org.apache.commons.lang3.StringUtils;
import org.jooq.exception.DataAccessException;
import org.nuiton.util.ResourceNotFoundException;

import java.lang.management.ManagementFactory;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;

@Path("/api/v1/admin")
@Produces(MediaType.APPLICATION_JSON)
public class AdminResource extends AbstractSecurityCarnetResource {
    protected static final String CLAIM_CAN_CREATE_ADMIN = "canCreateAdmin";
    protected static final String CLAIM_IS_OPERATOR = "isOperator";
    protected static final String CLAIM_DEPARTMENT_CODES = "departmentCodes";

    @Inject
    protected RegistrationPolicy registrationPolicy;

    @Inject
    protected AccountInvitationService invitationService;

    @POST
    @Path("/login")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response adminLogin(LoginBean loginBean) {

        Optional<Boolean> authenticate = adminDao.authenticate(loginBean.email, loginBean.password);
        if (authenticate.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        } else if (authenticate.get()) {
            Optional<FisholaAdmin> byEmail = adminDao.findByEmail(loginBean.email);
            String token = jwtHelper.createAdminToken(byEmail.get().getId());
            NewCookie adminCookie = createAdminTokenCookie(token);
            Response result = Response.noContent()
                    // Cannot use cookie() method as SameSite is not yet supported in NewCookie (but is planned to be soon)
                    .header("Set-Cookie", adminCookie+";SameSite=None")
                    .build();
            return result;
        } else {
            return Response.status(Response.Status.UNAUTHORIZED).build();
        }
    }

    @PUT
    @Path("/{adminId}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Audited(value = "admin.update", entityType = "fishola_admin", entityIdParam = "adminId")
    public Response updateAdmin(RegisterAdminBean bean, @PathParam("adminId") UUID adminId, @Context HttpServletRequest request) {
        FisholaAdmin currentAdmin = checkIsAdmin();
        if (!currentAdmin.getIsNationalAdmin() && !currentAdmin.getCanCreateAdmin()) {
            throw new ForbiddenException("Cannot update admin");
        }
        if (bean == null) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }
        // #164 : un opérateur édité par un admin régional est rattaché à l'intégralité de son
        // périmètre, sans sélection manuelle possible — le payload client est ignoré sur ce point.
        if (!currentAdmin.getIsNationalAdmin() && Boolean.TRUE.equals(bean.isOperator)) {
            bean.departmentCodes = adminDao.getAllowedDepartments(currentAdmin.getId());
        }
        // Cloisonnement : un modificateur non national ne peut affecter que des départements de son périmètre.
        if (!currentAdmin.getIsNationalAdmin() && bean.departmentCodes != null
                && !adminDao.getAllowedDepartments(currentAdmin.getId()).containsAll(bean.departmentCodes)) {
            throw new ForbiddenException("Un ou plusieurs départements sont hors de votre périmètre");
        }
        FisholaAdmin target = adminDao.findById(adminId)
                .orElseThrow(() -> new NotFoundException("Compte inconnu : " + adminId));
        // #188 : un modificateur non national ne gère que des comptes entièrement inclus dans son
        // périmètre — jamais un national, ni un compte d'un autre département (qu'il rattacherait au sien).
        if (!currentAdmin.getIsNationalAdmin()
                && (Boolean.TRUE.equals(target.getIsNationalAdmin())
                    || !adminDao.getAllowedDepartments(currentAdmin.getId()).containsAll(adminDao.getAllowedDepartments(adminId)))) {
            throw new ForbiddenException("Ce compte est hors de votre périmètre");
        }
        // #188 : un compte non national sans département verrait tout ; on refuse de vider son périmètre.
        if (!Boolean.TRUE.equals(target.getIsNationalAdmin())
                && (bean.departmentCodes == null || bean.departmentCodes.isEmpty())) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(Map.of(CLAIM_DEPARTMENT_CODES, "Au moins un département doit être associé au compte"))
                    .build();
        }
        adminDao.updateAdmin(
                adminId,
                bean.canCreateAdmin,
                bean.departmentCodes
        );
        return Response.noContent().build();
    }

    @POST
    @Path("/")
    @Consumes(MediaType.APPLICATION_JSON)
    @Audited(value = "admin.create", entityType = "fishola_admin")
    public Response registerAdmin(RegisterAdminBean bean, @Context HttpServletRequest request) {
        FisholaAdmin currentAdmin = checkIsAdmin();
        if (!currentAdmin.getIsNationalAdmin() && !currentAdmin.getCanCreateAdmin()) {
            throw new ForbiddenException("Cannot create admin");
        }
        if (bean == null) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }
        // #164 : un opérateur créé par un admin régional est rattaché à l'intégralité de son
        // périmètre, sans sélection manuelle possible — le payload client est ignoré sur ce point.
        // Un périmètre vide déclenche naturellement l'erreur de validation « au moins un
        // département » ci-dessous (cas théorique, un admin régional a toujours un périmètre).
        if (!currentAdmin.getIsNationalAdmin() && Boolean.TRUE.equals(bean.isOperator)) {
            bean.departmentCodes = adminDao.getAllowedDepartments(currentAdmin.getId());
        }
        // Cloisonnement : un créateur non national ne peut affecter que des départements de son périmètre.
        if (!currentAdmin.getIsNationalAdmin() && bean.departmentCodes != null
                && !adminDao.getAllowedDepartments(currentAdmin.getId()).containsAll(bean.departmentCodes)) {
            throw new ForbiddenException("Un ou plusieurs départements sont hors de votre périmètre");
        }
        String email = StringUtils.trimToEmpty(bean.email).toLowerCase();
        Map<String, String> validationErrors = staffCreationErrors(bean, email);
        if (!validationErrors.isEmpty()) {
            return Response.status(Response.Status.BAD_REQUEST).entity(validationErrors).build();
        }

        // Modèle par rôle : un opérateur n'est pas administrateur (jamais can_create_admin).
        boolean isOperator = Boolean.TRUE.equals(bean.isOperator);
        boolean canCreateAdmin = !isOperator && Boolean.TRUE.equals(bean.canCreateAdmin);

        // #376 : sans mot de passe saisi, le compte est créé tout de suite et son titulaire
        // reçoit un e-mail pour définir le sien.
        if (StringUtils.isBlank(bean.password)) {
            String pendingPassword = invitationService.newPendingPasswordHash();
            adminDao.create(email, pendingPassword, canCreateAdmin, false, isOperator,
                    bean.departmentCodes.toArray(String[]::new));
            invitationService.sendInvitation(request, email, AccountInvitationService.InvitedAccount.STAFF,
                    pendingPassword, null);
            return Response.ok().build();
        }
        return sendRegistrationVerification(bean, email, canCreateAdmin, isOperator, request);
    }

    private Map<String, String> staffCreationErrors(RegisterAdminBean bean, String email) {
        Map<String, String> validationErrors = new HashMap<>();
        if (StringUtils.isEmpty(email)) {
            validationErrors.put(CLAIM_EMAIL, "L'e-mail est obligatoire");
        } else if (!isEmailInValidFormat(email)) {
            // On vérifie qu'il n'y a pas déjà un compte avec cet email
            validationErrors.put(CLAIM_EMAIL, "Le format n'est pas correct");
        } else if (adminDao.findByEmail(email).isPresent()) {
            // On vérifie qu'il n'y a pas déjà un compte avec cet email
            validationErrors.put(CLAIM_EMAIL, "E-mail déjà utilisé");
        }
        if (bean.departmentCodes == null || bean.departmentCodes.isEmpty()) {
            validationErrors.put(CLAIM_DEPARTMENT_CODES, "Au moins un département doit être associé au compte");
        } else if (!bean.departmentCodes.stream().allMatch(Departments::isValidCode)) {
            validationErrors.put(CLAIM_DEPARTMENT_CODES, "Code département inconnu");
        }

        if (StringUtils.isNotBlank(bean.password)) {
            validatePassword(bean.password).ifPresent(error -> validationErrors.put("password", error));
        }
        return validationErrors;
    }

    /**
     * Création avec un mot de passe choisi par l'administrateur : le compte n'est créé
     * qu'une fois l'e-mail validé par son titulaire.
     */
    private Response sendRegistrationVerification(RegisterAdminBean bean, String email, boolean canCreateAdmin,
                                                  boolean isOperator, HttpServletRequest request) {
        String passwordHashed = adminDao.hashPassword(bean.password);
        Map<String, String> claims = new HashMap<>();
        claims.put(CLAIM_EMAIL, email);
        claims.put(CLAIM_PASSWORD_HASHED, passwordHashed);
        claims.put(CLAIM_DEPARTMENT_CODES, String.join(",", bean.departmentCodes));
        claims.put(CLAIM_CAN_CREATE_ADMIN, Boolean.toString(canCreateAdmin));
        claims.put(CLAIM_IS_OPERATOR, Boolean.toString(isOperator));

        String token = jwtHelper.createCustomToken("register-admin", 1, claims);

        if (config.autoVerifyAccounts()) {
            try {
                verifyAfterRegistrationFromMail(request, token);
            } catch (Exception eee) {
                log.error("Unable to verify token", eee);
            }
        } else {

            String apiBaseUrl = config.getApiUrl("/api/v1/admin/verify", request);
            String verifyUrl = String.format("%s?t=%s", apiBaseUrl, token);

            ImmutableCarnetMail.Builder builder = mailService.newMailFromTemplate(
                    "emails/admin-email-validation.html",
                    "verifyLink", verifyUrl,
                    CLAIM_EMAIL, bean.email);
            CarnetMail mail = builder
                    .addTos(email)
                    .subject("Carnet de pêche - Validation de votre e-mail")
                    .build();

            mailService.sendMail(mail);
        }

        return Response.ok().build();
    }

    @POST
    @Path("/logout")
    public Response adminLogout() {
        // Pour le logout on va générer un cookie qui va écraser/effacer le cookie normal
        NewCookie logoutCookie = dropAdminTokenCookie();
        Response result = Response.noContent()
                // Cannot use cookie() method as SameSite is not yet supported in NewCookie (but is planned to be soon)
                .header("Set-Cookie", logoutCookie+";SameSite=None")
                .build();
        return result;
    }

    @PUT
    @Path("/password")
    @Consumes(MediaType.APPLICATION_JSON)
    @Audited(value = "admin.password.change", entityType = "fishola_admin")
    public Response changePassword(ChangeAdminPasswordBean bean) {
        // Tout compte staff (admin OU opérateur) peut changer SON propre mot de passe (#55).
        FisholaAdmin admin = checkIsStaff();
        if (bean == null || StringUtils.isBlank(bean.oldPassword) || StringUtils.isBlank(bean.newPassword)) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }
        // Ré-authentifie avec l'ancien mot de passe (bcrypt nominatif ou repli national partagé).
        Optional<Boolean> authenticated = adminDao.authenticate(admin.getEmail(), bean.oldPassword);
        if (authenticated.isEmpty() || !authenticated.get()) {
            return Response.status(Response.Status.UNAUTHORIZED)
                    .entity(Map.of("oldPassword", "Mot de passe actuel incorrect")).build();
        }
        Optional<String> passwordError = validatePassword(bean.newPassword);
        if (passwordError.isPresent()) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(Map.of("newPassword", passwordError.get())).build();
        }
        adminDao.updatePassword(admin.getId(), adminDao.hashPassword(bean.newPassword));
        return Response.noContent().build();
    }


    @GET
    @Path("/check")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response adminCheck() throws ResourceNotFoundException {
        // Profil du staff connecté (admin OU opérateur) — sert au menu du back-office.
        FisholaAdmin currentAdmin = checkIsStaff();
        LoggedAdminBean loggedAdmin = new LoggedAdminBean(
                currentAdmin.getEmail(),
                currentAdmin.getIsNationalAdmin(),
                currentAdmin.getCanCreateAdmin(),
                currentAdmin.getIsOperator(),
                adminDao.getAllowedDepartments(currentAdmin.getId()),
                registrationPolicy.isBetaTestersMode()
        );
        loggedAdmin.deployedAt = backendStartTime();
        return Response.ok(loggedAdmin).build();
    }

    /** @return l'heure de démarrage du backend, en heure de Paris */
    private static LocalDateTime backendStartTime() {
        long startMillis = ManagementFactory.getRuntimeMXBean().getStartTime();
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(startMillis), ZoneId.of("Europe/Paris"));
    }

    /**
     * Triggered when admins opens the verify mail.
     * Success/failure will be displayed as an html page.
     */
    @GET
    @Path("/verify")
    public Response verifyAfterRegistrationFromMail(@Context HttpServletRequest request, @QueryParam("t") String token) {
        if (doVerifyAfterRegistration(request, token)) {
            String verifiedUrl = config.getApiUrl("/api/admin_verify_ok.html", request);
            Response success = Response.temporaryRedirect(URI.create(verifiedUrl)).build();
            return success;
        } else {
            String verifiedUrl = config.getApiUrl("/api/admin_verify_fail.html", request);
            Response error = Response.temporaryRedirect(URI.create(verifiedUrl)).build();
            return error;
        }
    }

    @GET
    @Path("/")
    public List<AdminProfileForAdmin> listAdmins() {
        // Écran « Administrateurs » : uniquement les comptes admin (opérateurs exclus).
        return listStaff(false);
    }

    @GET
    @Path("/operators")
    public List<AdminProfileForAdmin> listOperators() {
        // Écran « Opérateurs » : uniquement les comptes opérateur.
        return listStaff(true);
    }

    /**
     * Liste les comptes staff visibles par l'appelant, filtrés par rôle et par périmètre.
     * @param operators true => opérateurs uniquement ; false => administrateurs uniquement.
     */
    private List<AdminProfileForAdmin> listStaff(boolean operators) {
        FisholaAdmin currentAdmin = checkIsAdmin();
        List<FisholaAdmin> staff = adminDao.findAll();
        Set<String> allowedDepartments = getAllowedAdminDepartments();
        return staff.stream()
            .filter(admin -> Boolean.TRUE.equals(admin.getIsOperator()) == operators)
            .filter(admin -> {
                if (currentAdmin.getIsNationalAdmin()) {
                    return true;
                }
                // Un admin régional ne voit que le staff dont le périmètre recoupe le sien.
                Set<String> adminDepartments = adminDao.getAllowedDepartments(admin.getId());
                return !Collections.disjoint(allowedDepartments, adminDepartments);
            })
            .map(this.adminDao::toUserProfileForAdmin)
            .toList();
    }

    /**
     * Création d'un opérateur : même flux que {@link #registerAdmin} mais le rôle est imposé
     * par l'endpoint (isOperator = true, jamais can_create_admin).
     */
    @POST
    @Path("/operators")
    @Consumes(MediaType.APPLICATION_JSON)
    @Audited(value = "operator.create", entityType = "fishola_admin")
    public Response registerOperator(RegisterAdminBean bean, @Context HttpServletRequest request) {
        if (bean != null) {
            bean.isOperator = Boolean.TRUE;
            bean.canCreateAdmin = Boolean.FALSE;
        }
        return registerAdmin(bean, request);
    }

    /**
     * Mise à jour d'un opérateur (périmètre) : délègue à {@link #updateAdmin} en garantissant
     * qu'un opérateur ne reçoit jamais le droit de gestion des administrateurs.
     */
    @PUT
    @Path("/operators/{operatorId}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Audited(value = "operator.update", entityType = "fishola_admin", entityIdParam = "operatorId")
    public Response updateOperator(RegisterAdminBean bean, @PathParam("operatorId") UUID operatorId, @Context HttpServletRequest request) {
        if (bean != null) {
            bean.canCreateAdmin = Boolean.FALSE;
            // #164 : nécessaire pour que updateAdmin() applique le rattachement forcé au périmètre du modificateur.
            bean.isOperator = Boolean.TRUE;
        }
        return updateAdmin(bean, operatorId, request);
    }

    /**
     * Supprime un compte administrateur (#376). Cf. {@link #deleteStaff}.
     *
     * @param adminId compte supprimé
     * @return 204, 403 hors périmètre ou pour son propre compte, 404 si inconnu
     */
    @DELETE
    @Path("/{adminId}")
    @Audited(value = "admin.delete", entityType = "fishola_admin", entityIdParam = "adminId")
    public Response deleteAdmin(@PathParam("adminId") UUID adminId) {
        return deleteStaff(adminId, false);
    }

    /**
     * Supprime un compte technicien (#376). Cf. {@link #deleteStaff}.
     *
     * @param operatorId compte supprimé
     * @return 204, 403 hors périmètre ou pour son propre compte, 404 si inconnu
     */
    @DELETE
    @Path("/operators/{operatorId}")
    @Audited(value = "operator.delete", entityType = "fishola_admin", entityIdParam = "operatorId")
    public Response deleteOperator(@PathParam("operatorId") UUID operatorId) {
        return deleteStaff(operatorId, true);
    }

    /**
     * Change le rôle d'un compte (#376) : technicien ↔ administrateur départemental, sans
     * recréer le compte ; son périmètre et ses données sont conservés.
     *
     * @param adminId compte visé
     * @param bean    nouveau rôle
     * @return 204, 400 pour un rôle inconnu, 403 hors périmètre, pour son propre compte
     * ou pour un national, 404 si inconnu
     */
    @PUT
    @Path("/{adminId}/role")
    @Consumes(MediaType.APPLICATION_JSON)
    @Audited(value = "admin.role.change", entityType = "fishola_admin", entityIdParam = "adminId")
    public Response changeRole(@PathParam("adminId") UUID adminId, ChangeRoleBean bean) {
        FisholaAdmin currentAdmin = checkCanManageAccounts();
        String role = bean == null ? "" : StringUtils.trimToEmpty(bean.role);
        if (!ChangeRoleBean.OPERATOR.equals(role) && !ChangeRoleBean.DEPARTMENTAL_ADMIN.equals(role)) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(Map.of("role", "Rôle inconnu : technicien (OPERATOR) ou administrateur départemental (DEPARTMENTAL_ADMIN)"))
                    .build();
        }
        FisholaAdmin target = findManageableAccount(currentAdmin, adminId);
        if (Boolean.TRUE.equals(target.getIsNationalAdmin())) {
            throw new ForbiddenException("Le rôle d'un administrateur général ne se change pas depuis le back-office");
        }
        adminDao.changeRole(adminId, ChangeRoleBean.OPERATOR.equals(role));
        return Response.noContent().build();
    }

    /**
     * Suppression d'un compte staff depuis son écran (techniciens ou administrateurs).
     * Les données qu'il a produites sont conservées, cf. {@link fr.inrae.fishola.database.AdminDao#delete}.
     */
    private Response deleteStaff(UUID targetId, boolean operator) {
        FisholaAdmin currentAdmin = checkCanManageAccounts();
        FisholaAdmin target = findManageableAccount(currentAdmin, targetId);
        if (Boolean.TRUE.equals(target.getIsOperator()) != operator) {
            throw new NotFoundException("Compte inconnu : " + targetId);
        }
        adminDao.delete(targetId, currentAdmin.getId());
        return Response.noContent().build();
    }

    /**
     * Compte qu'un administrateur peut supprimer ou dont il peut changer le rôle (#376) :
     * jamais le sien ; pour un non national, ni un national ni un compte dont le
     * périmètre déborde du sien (même règle que la modification, #188).
     */
    private FisholaAdmin findManageableAccount(FisholaAdmin currentAdmin, UUID targetId) {
        FisholaAdmin target = adminDao.findById(targetId)
                .orElseThrow(() -> new NotFoundException("Compte inconnu : " + targetId));
        if (target.getId().equals(currentAdmin.getId())) {
            throw new ForbiddenException("Vous ne pouvez ni supprimer votre propre compte ni changer son rôle");
        }
        if (!Boolean.TRUE.equals(currentAdmin.getIsNationalAdmin())
                && (Boolean.TRUE.equals(target.getIsNationalAdmin())
                    || !adminDao.getAllowedDepartments(currentAdmin.getId())
                        .containsAll(adminDao.getAllowedDepartments(targetId)))) {
            throw new ForbiddenException("Ce compte est hors de votre périmètre");
        }
        return target;
    }

    private boolean doVerifyAfterRegistration(@Context HttpServletRequest request, @QueryParam("t") String token) {
        try {
            final Map<String, String> claims = jwtHelper.verifyCustomToken("register-admin", token);

            UnaryOperator<String> getClaimOrFail = claimName -> {
                String result = claims.get(claimName);
                Preconditions.checkState(StringUtils.isNotEmpty(result), "Claim absent: %s".formatted(claimName));
                return result;
            };

            String email = getClaimOrFail.apply(CLAIM_EMAIL);
            String departmentCodesString = getClaimOrFail.apply(CLAIM_DEPARTMENT_CODES);
            String[] departmentCodes = departmentCodesString.split(",");

            if (log.isInfoEnabled()) {
                log.infof("Email verified, create account for %s", email);
            }
            adminDao.create(
                    email,
                    getClaimOrFail.apply(CLAIM_PASSWORD_HASHED),
                    Boolean.parseBoolean(getClaimOrFail.apply(CLAIM_CAN_CREATE_ADMIN)),
                    false,
                    Boolean.parseBoolean(claims.getOrDefault(CLAIM_IS_OPERATOR, "false")),
                    departmentCodes
            );

            return true;
        } catch (DataAccessException dae) {
            // Cannot access DB: Silent catch, reset fail page will be shown
            log.warn("Password reset fail : DataAccesException", dae);
        }  catch (CarnetTechnicalException fte) {
            // Token may have expire: silent catch, reset fail page will be shown
            log.warn("Password reset fail : CarnetTechnicalException", fte);
        }  catch (JWTDecodeException jde) {
            // Token may have expire: silent catch, reset fail page will be shown
            log.warn("Password reset fail : JWTDecodeException", jde);
        }
        return false;
    }
}
