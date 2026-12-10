package fr.inrae.fishola.rest.security;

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

import com.auth0.jwt.exceptions.JWTDecodeException;
import com.google.common.base.Preconditions;
import fr.inrae.fishola.database.TripsDao;
import fr.inrae.fishola.entities.tables.pojos.FisholaAdmin;
import fr.inrae.fishola.entities.tables.pojos.FisholaUser;
import fr.inrae.fishola.exceptions.CarnetTechnicalException;
import fr.inrae.fishola.exceptions.NotAuthenticatedException;
import fr.inrae.fishola.exceptions.NotFoundException;
import fr.inrae.fishola.mails.CarnetMail;
import fr.inrae.fishola.mails.ImmutableCarnetMail;
import fr.inrae.fishola.rest.UserIdAndRenewal;
import fr.inrae.fishola.rest.audit.Audited;
import fr.inrae.fishola.rest.department.Departments;
import jakarta.inject.Inject;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.GET;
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

import java.net.URI;
import java.time.Year;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

@Path("/api/v1/security")
@Produces(MediaType.APPLICATION_JSON)
public class SecurityResource extends AbstractSecurityCarnetResource {

    public static final String UNKNOWN_USER_ERR_MESSAGE = "Utilisateur inconnu";
    public static final String REGISTRATION_CLOSED_MESSAGE =
            "Les inscriptions sont fermées : les comptes sont créés par l'équipe du projet.";

    private static final String CLAIM_FIRST_NAME = "firstName";
    private static final String CLAIM_LAST_NAME = "lastName";
    private static final String CLAIM_PSEUDO = "pseudo";
    private static final String CLAIM_RECEIVE_MAIL_NOTIFICATIONS = "receive_mail_notifications";
    private static final String CLAIM_POSTAL_CODE = "postalCode";
    private static final String CLAIM_BIRTH_YEAR = "birthYear";
    private static final Pattern POSTAL_CODE_PATTERN = Pattern.compile("^\\d{5}$");

    @Inject
    protected TripsDao tripsDao;

    @Inject
    protected RegistrationPolicy registrationPolicy;

    @Inject
    protected AccountInvitationService invitationService;

    /**
     * Indique à l'app pêcheur si l'inscription libre est ouverte (#192).
     *
     * @return l'état de l'inscription
     */
    @GET
    @Path("/registration")
    public RegistrationStatus getRegistrationStatus() {
        return new RegistrationStatus(registrationPolicy.isRegistrationOpen());
    }

    @PUT
    @Path("/register")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response register(RegisterBean bean, @Context HttpServletRequest request) {

        if (!registrationPolicy.isRegistrationOpen()) {
            return Response.status(Response.Status.FORBIDDEN)
                    .entity(Map.of("registration", REGISTRATION_CLOSED_MESSAGE))
                    .build();
        }
        if (bean == null) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        Map<String, String> validationErrors = new HashMap<>();

        if (StringUtils.isEmpty(bean.firstName)) {
            validationErrors.put(CLAIM_FIRST_NAME, "Le prénom est obligatoire");
        }

        String email = StringUtils.trimToEmpty(bean.email).toLowerCase();
        if (StringUtils.isEmpty(email)) {
            validationErrors.put(CLAIM_EMAIL, "L'e-mail est obligatoire");
        } else if (!isEmailInValidFormat(email)) {
            // On vérifie qu'il n'y a pas déjà un compte avec cet email
            validationErrors.put(CLAIM_EMAIL, "Le format n'est pas correct");
        } else if (usersDao.findByEmail(email).isPresent()) {
            // On vérifie qu'il n'y a pas déjà un compte avec cet email
            validationErrors.put(CLAIM_EMAIL, "E-mail déjà utilisé");
        }
        if (StringUtils.isEmpty(bean.pseudo)) {
            validationErrors.put(CLAIM_PSEUDO, "Le pseudo est obligatoire");
        }  else {
            List<FisholaUser> usersWithPseudo = usersDao.findByPseudo(bean.pseudo);
            if (!usersWithPseudo.isEmpty()) {
                validationErrors.put(CLAIM_PSEUDO, "Pseudo déjà utilisé");
            }
        }

        Optional<String> passwordError = validatePassword(bean.password);
        passwordError.ifPresent(error -> validationErrors.put("password", error));

        if (StringUtils.isEmpty(bean.postalCode) || !POSTAL_CODE_PATTERN.matcher(bean.postalCode).matches()) {
            validationErrors.put(CLAIM_POSTAL_CODE, "Le code postal est obligatoire et doit comporter 5 chiffres");
        }

        int minBirthYear = 1900;
        int maxBirthYear = Year.now().getValue() - 6;
        if (bean.birthYear == null || bean.birthYear < minBirthYear || bean.birthYear > maxBirthYear) {
            validationErrors.put(CLAIM_BIRTH_YEAR, "L'année de naissance est obligatoire et doit être comprise entre %d et %d".formatted(minBirthYear, maxBirthYear));
        }

        if (!validationErrors.isEmpty()) {
            Response response = Response
                    .status(Response.Status.BAD_REQUEST)
                    .entity(validationErrors)
                    .build();
            return response;
        }

        String passwordHashed = usersDao.hashPassword(bean.password);

        Map<String, String> claims = new HashMap<>();
        claims.put(CLAIM_EMAIL, email);
        claims.put(CLAIM_FIRST_NAME, bean.firstName);
        claims.put(CLAIM_LAST_NAME, bean.lastName);
        claims.put(CLAIM_PSEUDO, bean.pseudo);
        claims.put(CLAIM_RECEIVE_MAIL_NOTIFICATIONS, ""+ bean.acceptsMailNotifications);
        claims.put(CLAIM_PASSWORD_HASHED, passwordHashed);
        claims.put(CLAIM_POSTAL_CODE, bean.postalCode);
        claims.put(CLAIM_BIRTH_YEAR, ""+ bean.birthYear);

        String token = jwtHelper.createCustomToken("register", 1, claims);

        if (config.autoVerifyAccounts()) {
            try {
                verifyAfterRegistrationFromMail(request, token);
            } catch (Exception eee) {
                log.error("Unable to verify token", eee);
            }
        } else {

            String apiBaseUrl = config.getApiUrl("/api/v1/security/verify", request);
            String verifyUrl = String.format("%s?t=%s", apiBaseUrl, token);

            ImmutableCarnetMail.Builder builder = mailService.newMailFromTemplate(
                    "emails/email-validation.html",
                    "verifyLink", verifyUrl,
                    CLAIM_FIRST_NAME, bean.firstName);
            CarnetMail mail = builder
                    .addTos(email)
                    .subject("Carnet de pêche - Validation de votre e-mail")
                    .build();

            mailService.sendMail(mail);
        }

        return Response.ok().build();
    }

    /**
     * Triggered when users opens the verify mail and does not have app installed.
     * Success/failure will be displayed as an html page.
     */
    @GET
    @Path("/verify")
    public Response verifyAfterRegistrationFromMail(@Context HttpServletRequest request, @QueryParam("t") String token) {
        if (doVerifyAfterRegistration(request, token)) {
            String verifiedUrl = config.getApiUrl("/api/verify_ok.html", request);
            Response success = Response.temporaryRedirect(URI.create(verifiedUrl)).build();
            return success;
        } else {
            String verifiedUrl = config.getApiUrl("/api/verify_fail.html", request);
            Response error = Response.temporaryRedirect(URI.create(verifiedUrl)).build();
            return error;
        }
    }
    /**
     * Triggered when users opens the verify mail and does have app installed.
     * Success/failure will be displayed as an HTTP response code
     */
    @GET
    @Path("/verify-app")
    public Response verifyAfterRegistrationFromApp(@Context HttpServletRequest request, @QueryParam("t") String token) {
        if (doVerifyAfterRegistration(request, token)) {
            return Response.ok().build();
        } else {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }
    }

    private boolean doVerifyAfterRegistration(@Context HttpServletRequest request, @QueryParam("t") String token) {
        try {
            final Map<String, String> claims = jwtHelper.verifyCustomToken("register", token);

            UnaryOperator<String> getClaimOrFail = claimName -> {
                String result = claims.get(claimName);
                Preconditions.checkState(StringUtils.isNotEmpty(result), "Claim absent: %s".formatted(claimName));
                return result;
            };

            UnaryOperator<String> getClaimOrNull = claimName -> {
                String value = claims.get(claimName);
                String result = StringUtils.trimToNull(value);
                return result;
            };

            String email = getClaimOrFail.apply(CLAIM_EMAIL);

            // Un lien de validation reçu avant la fermeture ne crée plus de compte (#192).
            if (!registrationPolicy.isRegistrationOpen()) {
                log.infof("Registration closed, account not created for %s", email);
                return false;
            }

            if (log.isInfoEnabled()) {
                log.infof("Email verified, create account for %s", email);
            }

            usersDao.create(
                    getClaimOrFail.apply(CLAIM_FIRST_NAME),
                    getClaimOrNull.apply(CLAIM_LAST_NAME),
                    getClaimOrFail.apply(CLAIM_PSEUDO),
                    email,
                    getClaimOrFail.apply(CLAIM_PASSWORD_HASHED),
                    Boolean.parseBoolean(getClaimOrFail.apply(CLAIM_RECEIVE_MAIL_NOTIFICATIONS)),
                    getClaimOrFail.apply(CLAIM_POSTAL_CODE),
                    Integer.parseInt(getClaimOrFail.apply(CLAIM_BIRTH_YEAR))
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

    @POST
    @Path("/login")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response login(LoginBean bean) {

        Optional<Boolean> authenticate = usersDao.authenticate(bean.email, bean.password);
        if (authenticate.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        } else if (authenticate.get()) {

            Optional<FisholaUser> byEmail = usersDao.findByEmail(bean.email);
            Preconditions.checkState(byEmail.isPresent(), "Impossible de trouver l'utilisateur : %s".formatted(bean.email));
            UUID userId = byEmail.get().getId();

            String token = jwtHelper.createUserToken(userId);

            NewCookie loginCookie = createUserTokenCookie(token);
            Response result = Response.ok()
            // Cannot use cookie() method as SameSite is not yet supported in NewCookie (but is planned to be soon)
            .header("Set-Cookie", loginCookie+";SameSite=None")
            .build();
            return result;
        } else {
            return Response.status(Response.Status.UNAUTHORIZED).build();
        }

    }

    /**
     * Password reset request: sends an email allowing user to modify his password.
     * @param reset the email on which password should be reset and the new desired password
     * @return 200 if password request mail was sent, 404 if mail not found
     */
    @POST
    @Path("/request-password-reset")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response requestPasswordReset(LoginBean reset, @Context HttpServletRequest request) {
        Optional<FisholaUser> correspondingUser = usersDao.findByEmail(reset.email);
        if (correspondingUser.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        } else {
            // Step 1: check that user with given email exists
            // NB : ensured by the test above

            // Step 2: validate & hash password
            Optional<String> passwordError = validatePassword(reset.password);
            Map<String, String> validationErrors = new LinkedHashMap<>();
            passwordError.ifPresent(error -> validationErrors.put("password", error));
            if (!validationErrors.isEmpty()) {
                Response response = Response
                        .status(Response.Status.BAD_REQUEST)
                        .entity(validationErrors)
                        .build();
                return response;
            }
            String passwordHashed = usersDao.hashPassword(reset.password);

            // Step 3: Prepare a special token that will allow user to reset password once clicked from emails
            Map<String, String> claims = new HashMap<>();
            claims.put(CLAIM_EMAIL, reset.email);
            claims.put(CLAIM_PASSWORD_HASHED, passwordHashed);
            String token = jwtHelper.createCustomToken("reset-password", 1, claims);
            String apiBaseUrl = config.getApiUrl("/api/v1/security/reset-password", request);
            String resetUrl = String.format("%s?t=%s", apiBaseUrl, token);

            // Step 4: send mail
            ImmutableCarnetMail.Builder builder = mailService.newMailFromTemplate(
                    "emails/password_reset.html",
                    "resetLink", resetUrl,
                    CLAIM_FIRST_NAME, correspondingUser.get().getFirstName());
            CarnetMail mail = builder
                    .addTos(reset.email)
                    .subject("Carnet de pêche - Réinitialisation de votre mot de passe")
                    .build();

            mailService.sendMail(mail);
            return Response.ok().build();
        }
    }

    /**
     * Triggered when users opens the reset mail and does not have app installed.
     * Success/failure will be displayed as an html page.
     */
    @GET
    @Path("/reset-password")
    public Response resetPasswordFromMail(@Context HttpServletRequest request, @QueryParam("t") String token) {
        if (doResetPassword(request, token)) {
            String verifiedUrl = config.getApiUrl("/api/password_reset_ok.html", request);
            Response success = Response.temporaryRedirect(URI.create(verifiedUrl)).build();
            return success;
        } else {
            String verifiedUrl = config.getApiUrl("/api/password_reset_fail.html", request);
            Response error = Response.temporaryRedirect(URI.create(verifiedUrl)).build();
            return error;
        }
    }
    /**
     * Triggered when users opens the reset mail and does have app installed.
     * Success/failure will be displayed as an HTTP response code
     */
    @GET
    @Path("/reset-password-app")
    public Response resetPasswordFromApp(@Context HttpServletRequest request, @QueryParam("t") String token) {
        if (doResetPassword(request, token)) {
            return Response.ok().build();
        } else {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }
    }

    private Boolean doResetPassword(HttpServletRequest request, String token) {
        try {
            final Map<String, String> claims = jwtHelper.verifyCustomToken("reset-password", token);
            UnaryOperator<String> getClaimOrFail = claimName -> {
                String result = claims.get(claimName);
                Preconditions.checkState(StringUtils.isNotEmpty(result), "Claim absent: %s".formatted(claimName));
                return result;
            };
            String email = getClaimOrFail.apply(CLAIM_EMAIL);
            String newPasswordHashed = getClaimOrFail.apply(CLAIM_PASSWORD_HASHED);
            if (log.isInfoEnabled()) {
                log.infof("Password reset for %s", email);
            }
            Optional<FisholaUser> user = usersDao.findByEmail(email);
            if (user.isPresent()) {
                FisholaUser existingUser = user.get();
                existingUser.setPassword(newPasswordHashed);
                usersDao.updateUser(existingUser);
                return true;
            }
        } catch (DataAccessException dae) {
            // Cannot access DB: Silent catch, reset fail page will be shown
            log.warn("Password reset fail : DataAccesException", dae);
        }  catch (CarnetTechnicalException fte) {
            // Token may have expire: silent catch, reset fail page will be shown
            log.warn("Password reset fail : CarnetTechnicalException", fte);
        } catch (JWTDecodeException jde) {
            // Token may have expire: silent catch, reset fail page will be shown
            log.warn("Password reset fail : JWTDecodeException", jde);
        }
        return false;
    }

    @POST
    @Path("/password")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response updatePassword(UpdatePasswordBean bean) {

        if (bean == null) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        UserIdAndRenewal userIdAndRenewal = getUserIdOrRenew();
        UUID userId = userIdAndRenewal.userId();

        Optional<FisholaUser> user = usersDao.findById(userId);
        boolean loginResult = user.map(FisholaUser::getEmail)
                .map(email -> usersDao.authenticate(email, bean.currentPassword))
                .map(optional -> optional.orElse(false)) // authent failed
                .orElse(false); // user not found

        Map<String, String> validationErrors = new HashMap<>();

        if (loginResult) {

            Optional<String> passwordError = validatePassword(bean.newPassword);
            passwordError.ifPresent(error -> validationErrors.put("newPassword", error));

        } else {
            validationErrors.put("currentPassword", "Mot de passe erroné");
        }

        if (!validationErrors.isEmpty()) {
            Response.ResponseBuilder builder = Response
                    .status(Response.Status.BAD_REQUEST)
                    .entity(validationErrors);
            Response response = buildResponse(builder, userIdAndRenewal);
            return response;
        }

        Preconditions.checkState(user.isPresent(), "Si l'utilisateur n'était pas trouvé on aurait failé avant");

        FisholaUser existingUser = user.get();
        String hashedPassword = usersDao.hashPassword(bean.newPassword);
        existingUser.setPassword(hashedPassword);

        usersDao.updateUser(existingUser);

        Response result = noContent(userIdAndRenewal);
        return result;
    }

    @POST
    @Path("/logout")
    public Response logout() {
        // Pour le logout on va générer un cookie qui va écraser/effacer le cookie normal
        NewCookie logoutCookie = dropUserTokenCookie();
        Response result = Response.noContent()
                // Cannot use cookie() method as SameSite is not yet supported in NewCookie (but is planned to be soon)
                .header("Set-Cookie", logoutCookie+";SameSite=None")
        .build();
        return result;
    }

    protected UserProfile toUserProfile(FisholaUser input) {
        ImmutableUserProfile.Builder builder = ImmutableUserProfile.builder()
                .id(input.getId())
                .email(input.getEmail())
                .firstName(input.getFirstName())
                .pseudo(input.getPseudo())
                .lastName(Optional.ofNullable(input.getLastName()))
                .birthYear(Optional.ofNullable(input.getBirthYear()))
                .gender(Optional.ofNullable(input.getGender()))
                .sampleBaseId(encodeSampleBaseId(input.getSampleBaseId()))
                .acceptsMailNotifications(input.getAcceptsMailNotifications())
                .lastNewsSeenDate(input.getLastNewsSeenDate());
        ImmutableUserProfile result = builder.build();
        return result;
    }

    protected static final char[] ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ".toCharArray();

    public static String encodeSampleBaseId(final int rawNumber) {
        int low = rawNumber % ALPHABET.length;
        String result = String.valueOf(ALPHABET[low]);
        int remaining = rawNumber - ALPHABET.length;
        if (remaining >= 0) {
            int high = remaining / ALPHABET.length;
            result = encodeSampleBaseId(high) + result;
        }
        return result;
    }

    @GET
    @Path("/profile")
    public Response getProfile() {
        UserIdAndRenewal userIdAndRenewal = getUserIdOrRenew();
        UUID userId = userIdAndRenewal.userId();
        Optional<FisholaUser> optional = usersDao.findById(userId);
        FisholaUser user = optional.orElseThrow(() -> {throw new NotAuthenticatedException(UNKNOWN_USER_ERR_MESSAGE);});
        UserProfile result = toUserProfile(user);
        Response response = wrapEntity(result, userIdAndRenewal);
        return response;
    }

    @PUT
    @Path("/profile")
    public Response saveProfile(UserProfile profile) {
        UserIdAndRenewal userIdAndRenewal = getUserIdOrRenew();
        UUID userId = userIdAndRenewal.userId();
        Optional<FisholaUser> optional = usersDao.findById(userId);
        FisholaUser user = optional.orElseThrow(() -> {throw new NotAuthenticatedException(UNKNOWN_USER_ERR_MESSAGE);});

        user.setFirstName(profile.firstName());
        user.setLastName(profile.lastName().map(StringUtils::trimToNull).orElse(null));
        user.setPseudo(profile.pseudo());
        user.setEmail(profile.email().toLowerCase());
        user.setBirthYear(profile.birthYear().orElse(null));
        user.setGender(profile.gender().orElse(null));
        user.setAcceptsMailNotifications(profile.acceptsMailNotifications());
        user.setLastNewsSeenDate(profile.lastNewsSeenDate());

        Map<String, String> validationErrors = validateProfile(user);

        if (!validationErrors.isEmpty()) {
            Response.ResponseBuilder responseBuilder = Response
                    .status(Response.Status.BAD_REQUEST)
                    .entity(validationErrors);
            Response response = buildResponse(responseBuilder, userIdAndRenewal);
            return response;
        }

        usersDao.updateUser(user);

        Response response = noContent(userIdAndRenewal);
        return response;
    }

    @DELETE
    @Path("/profile")
    public Response safeDeleteByAnonymiseUser() {
        UserIdAndRenewal userIdAndRenewal = getUserIdOrRenew();
        UUID userId = userIdAndRenewal.userId();
        Optional<FisholaUser> optional = usersDao.findById(userId);
        FisholaUser user = optional.orElseThrow(() -> {
            throw new NotAuthenticatedException(UNKNOWN_USER_ERR_MESSAGE);
        });
        usersDao.safeDeleteByAnonymiseUser(user);

        return logout();
    }
    protected Map<String, String> validateProfile(FisholaUser bean) {

        Map<String, String> result = new HashMap<>();

        if (StringUtils.isEmpty(bean.getFirstName())) {
            result.put(CLAIM_FIRST_NAME, "Le prénom est obligatoire");
        }

        if (StringUtils.isEmpty(bean.getEmail())) {
            result.put(CLAIM_EMAIL, "L'e-mail est obligatoire");
        } else if (!isEmailInValidFormat(bean.getEmail())) {
            // On vérifie qu'il n'y a pas déjà un compte avec cet email
            result.put(CLAIM_EMAIL, "Le format n'est pas correct");
        } else {
            Optional<FisholaUser> existingUser = usersDao.findByEmail(bean.getEmail());
            if (existingUser.isPresent() && !bean.getId().equals(existingUser.get().getId())) {
                // On vérifie qu'il n'y a pas déjà un compte avec cet email
                result.put(CLAIM_EMAIL, "E-mail déjà utilisé");
            }
        }

        if (StringUtils.isEmpty(bean.getPseudo())) {
            result.put(CLAIM_PSEUDO, "Le pseudo est obligatoire");
        }  else {
            List<FisholaUser> usersWithPseudo = usersDao.findByPseudo(bean.getPseudo());
            if (usersWithPseudo.size() > 1 || (usersWithPseudo.size() == 1 && !bean.getId().equals(usersWithPseudo.getFirst().getId()))) {
                result.put(CLAIM_PSEUDO, "Pseudo déjà utilisé");
            }
        }
        return result;
    }

    @GET
    @Path("/settings")
    public Response getSettings() {
        UserIdAndRenewal userIdAndRenewal = getUserIdOrRenew();
        UUID userId = userIdAndRenewal.userId();
        Optional<FisholaUser> optional = usersDao.findById(userId);
        FisholaUser user = optional.orElseThrow(() -> {throw new NotAuthenticatedException(UNKNOWN_USER_ERR_MESSAGE);});

        UserSettings result = ImmutableUserSettings.builder()
                .promptWeight(user.getPromptWeight())
                .promptSamples(user.getPromptSamples())
                .build();
        Response response = wrapEntity(result, userIdAndRenewal);
        return response;
    }

    @PUT
    @Path("/settings")
    public Response saveSettings( UserSettings settings) {
        UserIdAndRenewal userIdAndRenewal = getUserIdOrRenew();
        UUID userId = userIdAndRenewal.userId();
        Optional<FisholaUser> optional = usersDao.findById(userId);
        FisholaUser user = optional.orElseThrow(() -> {throw new NotAuthenticatedException(UNKNOWN_USER_ERR_MESSAGE);});

        user.setPromptWeight(settings.promptWeight());
        user.setPromptSamples(settings.promptSamples());

        usersDao.updateUser(user);

        Response response = noContent(userIdAndRenewal);
        return response;
    }

    @PUT
    @Path("/favorite-waterEntities")
    public Response modifyFavoriteWaterEntities(Set<UUID> newFavoriteWaterEntityUUIDs) {
        UserIdAndRenewal userIdAndRenewal = getUserIdOrRenew();
        UUID userId = userIdAndRenewal.userId();
        Optional<FisholaUser> optional = usersDao.findById(userId);
        FisholaUser user = optional.orElseThrow(() -> {throw new NotAuthenticatedException(UNKNOWN_USER_ERR_MESSAGE);});
        usersDao.updateFavoriteWaterEntities(user.getId(), newFavoriteWaterEntityUUIDs);
        Response response = noContent(userIdAndRenewal);
        return response;
    }

    protected UserProfileForAdmin toUserProfileForAdmin(FisholaUser input) {
        ImmutableUserProfileForAdmin result = ImmutableUserProfileForAdmin.builder()
                .id(input.getId())
                .email(input.getEmail())
                .firstName(input.getFirstName())
                .lastName(Optional.ofNullable(input.getLastName()))
                .birthYear(Optional.ofNullable(input.getBirthYear()))
                .postalCode(Optional.ofNullable(input.getPostalCode()))
                .gender(Optional.ofNullable(input.getGender()))
                .excludeFromExports(input.getExcludeFromExports())
                .createdOn(input.getCreatedOn())
                .acceptsEmailNotifications(input.getAcceptsMailNotifications())
                .build();
        return result;
    }

    @GET
    @Path("/users")
    public List<UserProfileForAdmin> listUsers() {
        // #188 (E1) : ouvert à tout le staff ; hors national, borné aux pêcheurs du périmètre,
        // c'est-à-dire ayant pêché dans l'un de ses départements ou dont le code postal y est.
        checkIsStaff();
        Set<String> allowedDepartments = getAllowedAdminDepartments();
        // TODO AThimel 07/07/2020 Pagination
        List<FisholaUser> users = usersDao.findAll();
        if (!allowedDepartments.isEmpty()) {
            Set<UUID> fishedInPerimeter = tripsDao.findOwnerIdsInDepartments(allowedDepartments);
            users = users.stream()
                    .filter(user -> fishedInPerimeter.contains(user.getId())
                            || Departments.fromPostalCode(user.getPostalCode()).filter(allowedDepartments::contains).isPresent())
                    .toList();
        }
        List<UserProfileForAdmin> result = users.stream()
                .map(this::toUserProfileForAdmin)
                .toList();
        return result;
    }

    /**
     * Crée un compte pêcheur depuis le back-office (#376) ; le titulaire reçoit un
     * e-mail pour définir son mot de passe. Un administrateur départemental ne crée que
     * des pêcheurs dont le code postal est dans son périmètre, ce qui les fait
     * apparaître dans sa liste.
     *
     * @param bean    e-mail, prénom, nom et code postal du pêcheur
     * @param request requête courante, pour le lien de l'e-mail
     * @return 200, 400 avec les erreurs par champ, 403 hors périmètre
     */
    @POST
    @Path("/users")
    @Consumes(MediaType.APPLICATION_JSON)
    @Audited(value = "user.create", entityType = "fishola_user")
    public Response createUser(CreateAnglerBean bean, @Context HttpServletRequest request) {
        FisholaAdmin currentAdmin = checkCanManageAccounts();
        if (bean == null) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }
        boolean national = Boolean.TRUE.equals(currentAdmin.getIsNationalAdmin());
        String email = StringUtils.trimToEmpty(bean.email).toLowerCase();
        String firstName = StringUtils.trimToEmpty(bean.firstName);
        String postalCode = StringUtils.trimToNull(bean.postalCode);
        Map<String, String> errors = anglerCreationErrors(email, firstName, postalCode, national);
        if (!errors.isEmpty()) {
            return Response.status(Response.Status.BAD_REQUEST).entity(errors).build();
        }
        if (!national && Departments.fromPostalCode(postalCode)
                .filter(getAllowedAdminDepartments()::contains).isEmpty()) {
            throw new ForbiddenException("Ce code postal est hors de votre périmètre");
        }
        String lastName = StringUtils.trimToNull(bean.lastName);
        String pendingPassword = invitationService.newPendingPasswordHash();
        usersDao.create(firstName, lastName, usersDao.uniquePseudo(firstName, lastName), email,
                pendingPassword, false, postalCode, null);
        invitationService.sendInvitation(request, email, AccountInvitationService.InvitedAccount.ANGLER,
                pendingPassword, firstName);
        return Response.ok().build();
    }

    private Map<String, String> anglerCreationErrors(String email, String firstName, String postalCode,
                                                     boolean national) {
        Map<String, String> errors = new LinkedHashMap<>();
        if (email.isEmpty()) {
            errors.put(CLAIM_EMAIL, "L'e-mail est obligatoire");
        } else if (!isEmailInValidFormat(email)) {
            errors.put(CLAIM_EMAIL, "Le format n'est pas correct");
        } else if (usersDao.findByEmail(email).isPresent()) {
            errors.put(CLAIM_EMAIL, "E-mail déjà utilisé");
        }
        if (firstName.isEmpty()) {
            errors.put(CLAIM_FIRST_NAME, "Le prénom est obligatoire");
        }
        if (postalCode == null && !national) {
            errors.put(CLAIM_POSTAL_CODE, "Le code postal est obligatoire : il rattache le pêcheur à votre périmètre");
        } else if (postalCode != null && !POSTAL_CODE_PATTERN.matcher(postalCode).matches()) {
            errors.put(CLAIM_POSTAL_CODE, "Le code postal doit comporter 5 chiffres");
        }
        return errors;
    }

    /**
     * Le titulaire d'un compte créé pour lui définit son mot de passe depuis le lien
     * reçu par e-mail (#376). Public : le jeton du lien fait foi.
     *
     * @param bean jeton du lien et mot de passe choisi
     * @return 204, ou 400 avec le message à afficher
     */
    @POST
    @Path("/define-password")
    @Consumes(MediaType.APPLICATION_JSON)
    @Audited(value = "account.password.define", entityType = "account")
    public Response definePassword(DefinePasswordBean bean) {
        Optional<String> error = bean == null
                ? Optional.of(AccountInvitationService.INVALID_LINK)
                : invitationService.definePassword(bean.token, bean.password);
        return error
                .map(message -> Response.status(Response.Status.BAD_REQUEST).entity(Map.of("password", message)).build())
                .orElseGet(() -> Response.noContent().build());
    }

    @PUT
    @Path("/users/{userId}")
    public Response updateUser(@PathParam("userId") UUID userId, UserProfileForAdmin user) {
        checkIsNationalAdmin();
        Preconditions.checkArgument(userId.equals(user.id()), "L'identifiant ne correspond pas");
        Optional<FisholaUser> optional = usersDao.findById(userId);
        NotFoundException.check(optional.isPresent(), "L'utilisateur n'existe pas : " + userId);
        FisholaUser existingUser = optional.get();
        // On ne met volontairement pas les autres champs à jour car c'est juste pour la partie admin
        existingUser.setExcludeFromExports(user.excludeFromExports());
        usersDao.updateUser(existingUser);
        return Response.noContent().build();
    }


    @DELETE
    @Path("/users/{userId}")
    public Response deleteUser(@PathParam("userId") UUID userId) {
        checkIsNationalAdmin();
        Optional<FisholaUser> optional = usersDao.findById(userId);
        NotFoundException.check(optional.isPresent(), "L'utilisateur n'existe pas : " + userId);
        FisholaUser existingUser = optional.get();
        tripsDao.unsetOwner(userId);
        usersDao.deleteUser(existingUser);
        return Response.noContent().build();
    }
}
