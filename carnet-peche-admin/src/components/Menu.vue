<!--
  #%L
  Carnet de pêche :: Admin
  %%
  Copyright (C) 2019 - 2021 INRAE - UMR CARRTEL
  %%
  This program is free software: you can redistribute it and/or modify
  it under the terms of the GNU Affero General Public License as published by
  the Free Software Foundation, either version 3 of the License, or
  (at your option) any later version.

  This program is distributed in the hope that it will be useful,
  but WITHOUT ANY WARRANTY; without even the implied warranty of
  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
  GNU General Public License for more details.

  You should have received a copy of the GNU Affero General Public License
  along with this program.  If not, see <http://www.gnu.org/licenses/>.
  #L%
  -->
<template>
  <b-navbar>
    <template v-slot:brand>
      <b-navbar-item tag="router-link" :to="{ path: '/' }">
        <img class="logo logo-light" src="/img/logo-carnet.svg" alt="Carnet de pêche"/>
        <img class="logo logo-dark" src="/img/logo-carnet-dark.svg" alt="Carnet de pêche"/>
      </b-navbar-item>
    </template>
    <template v-slot:start>
      <b-navbar-dropdown label="Référentiels" v-if="loggedAdmin.isNationalAdmin">
        <b-navbar-item tag="router-link" :to="{ name: 'species' }">
          Espèces
        </b-navbar-item>
        <b-navbar-item tag="router-link" :to="{ name: 'weathers' }">
          Météo
        </b-navbar-item>
        <b-navbar-item tag="router-link" :to="{ name: 'techniques' }">
          Techniques de pêche
        </b-navbar-item>
      </b-navbar-dropdown>
      <b-navbar-dropdown label="Paramétrage">
        <b-navbar-item tag="router-link" :to="{ name: 'authorized-samples' }" v-if="!loggedAdmin.isOperator">
          Maillages et tailles maximales
        </b-navbar-item>
        <b-navbar-item tag="router-link" :to="{ name: 'my-referentials' }" v-if="!loggedAdmin.isNationalAdmin">
          Mes référentiels
        </b-navbar-item>
      </b-navbar-dropdown>
      <b-navbar-dropdown label="Documentations" v-if="loggedAdmin.isNationalAdmin">
        <b-navbar-item tag="router-link" :to="{ name: 'editorial-pages' }">
          Pages éditoriales
        </b-navbar-item>
        <b-navbar-item tag="router-link" :to="{ name: 'documentation' }">
          En téléchargement
        </b-navbar-item>
        <b-navbar-item tag="router-link" :to="{ name: 'news' }">
          Communications
        </b-navbar-item>
      </b-navbar-dropdown>
      <b-navbar-item tag="router-link" :to="{ name: 'news' }" v-else-if="!loggedAdmin.isOperator">
        Communications
      </b-navbar-item>
      <b-navbar-item tag="router-link" :to="{ name: 'trips' }">
        Sorties
      </b-navbar-item>
      <b-navbar-item tag="router-link" :to="{ name: 'catches-to-validate' }">
        Prises à valider
      </b-navbar-item>
      <b-navbar-item tag="router-link" :to="{ name: 'competitions' }">
        Concours
      </b-navbar-item>
      <b-navbar-dropdown label="Utilisateurs">
        <b-navbar-item tag="router-link" :to="{ name: 'users' }">
          Pêcheurs
        </b-navbar-item>
        <b-navbar-item tag="router-link" :to="{ name: 'admins' }" v-if="loggedAdmin.canCreateAdmins">
          Administrateurs
        </b-navbar-item>
        <b-navbar-item tag="router-link" :to="{ name: 'operators' }" v-if="loggedAdmin.isNationalAdmin || loggedAdmin.canCreateAdmins">
          Techniciens
        </b-navbar-item>
        <b-navbar-item tag="router-link" :to="{ name: 'accounts' }" v-if="loggedAdmin.isNationalAdmin && loggedAdmin.betaTestersMode">
          Inscriptions et import de comptes
        </b-navbar-item>
        <b-navbar-item tag="router-link" :to="{ name: 'newsletter-subscriptions' }" v-if="!loggedAdmin.isOperator">
          Inscrits à la newsletter
        </b-navbar-item>
        <b-navbar-item tag="router-link" :to="{ name: 'user-feedbacks' }" v-if="loggedAdmin.isNationalAdmin">
          Retours utilisateurs
        </b-navbar-item>
      </b-navbar-dropdown>
      <b-navbar-item tag="router-link" :to="{ name: 'audit-log' }" v-if="loggedAdmin.isNationalAdmin">
        Journal d'audit
      </b-navbar-item>
      <b-navbar-dropdown label="Saisie captures" v-if="loggedAdmin.isOperator || loggedAdmin.isNationalAdmin || loggedAdmin.canCreateAdmins">
        <b-navbar-item tag="router-link" :to="{ name: 'operator-import-carnet-volontaire' }">
          Import carnet volontaire
        </b-navbar-item>
        <b-navbar-item tag="router-link" :to="{ name: 'operator-manual-entry-carnet-volontaire' }">
          Saisie carnet volontaire
        </b-navbar-item>
        <b-navbar-item tag="router-link" :to="{ name: 'operator-import-survey' }">
          Import enquête terrain
        </b-navbar-item>
        <b-navbar-item tag="router-link" :to="{ name: 'operator-manual-entry-survey' }">
          Saisie enquête terrain
        </b-navbar-item>
      </b-navbar-dropdown>
    </template>

    <template v-slot:end>
      <b-navbar-item tag="router-link" :to="{ name: 'help' }" class="help-link">
        <b-icon icon="help-circle" size="is-medium"></b-icon>
        Aide
      </b-navbar-item>
      <b-navbar-item tag="a" class="help-link" @click="feedbackOpen = true">
        <b-icon icon="message-alert" size="is-medium"></b-icon>
        Des retours ?
      </b-navbar-item>
      <b-navbar-item class="user-dropdown-wrapper">
        <b-dropdown
          class="is-right"
        >
          <template #trigger>
            <div class="logged-admin">
              <b-icon icon="account-circle" size="is-medium"></b-icon>
              <span class="username">{{ loggedAdmin.email.split('@')[0] }}</span>
              <b-icon icon="menu-down" size="is-small"></b-icon>
            </div>
          </template>

          <!-- Items -->
          <b-dropdown-item custom>
            <div class="role-info">
              <b>{{ roleLabel }}</b>
              <div v-if="!loggedAdmin.isNationalAdmin && perimeterNames.length" class="perimeter">
                <span class="perimeter-label">Départements :</span>
                {{ perimeterNames.join(', ') }}
              </div>
              <div v-if="deployedAt" class="deployed-at">Dernier déploiement : {{ deployedAt }}</div>
            </div>
          </b-dropdown-item>
          <!-- Mode nuit (#208) : mémorisé sur ce poste. -->
          <b-dropdown-item custom>
            <div class="theme-choice">
              <span>Apparence</span>
              <div class="select is-small">
                <select v-model="themePreference" @change="changeTheme">
                  <option value="light">Clair</option>
                  <option value="dark">Sombre</option>
                  <option value="system">Selon le système</option>
                </select>
              </div>
            </div>
          </b-dropdown-item>
          <b-dropdown-item has-link>
            <router-link :to="{ name: 'change-password' }">
              <b-icon icon="lock-reset" size="is-small"></b-icon>
              Changer mon mot de passe
            </router-link>
          </b-dropdown-item>
          <b-dropdown-item>
            <div class="logout-item">
              <b-button
                class="logout-button"
                type="is-danger"
                size="is-small"
                outlined
                @click="doLogout()"
              >

                <b-icon icon="logout" size="is-small"></b-icon>
                Déconnexion
              </b-button>
            </div>
          </b-dropdown-item>
        </b-dropdown>
      </b-navbar-item>
      <div class="user-dropdown-wrapper-responsive">
        <b-button
          class="logout-button"
          type="is-danger"
          size="is-small"
          outlined
          @click="doLogout()"
        >

          <b-icon icon="logout" size="is-small"></b-icon>
          Se déconnecter du compte {{ loggedAdmin.email }}
        </b-button>
      </div>
    </template>
  </b-navbar>
  <FeedbackModal v-model:active="feedbackOpen" :email="loggedAdmin.email" />
</template>

<script setup lang="ts">
import router from "@/router";

import FeedbackModal from "@/components/FeedbackModal.vue";

import BackendService from "@/services/BackendService";
import UtilityServices from "@/services/UtilityServices";
import ThemeService, { ThemePreference } from "@/services/ThemeService";
import {BButton, BDropdown, BDropdownItem, BIcon, BNavbar, BNavbarDropdown, BNavbarItem, useToast} from "buefy";
import {computed, onMounted, ref, Ref} from "vue";

const loggedAdmin: Ref<Admin> = ref({ email: "" });
const themePreference: Ref<ThemePreference> = ref(ThemeService.getPreference());
const feedbackOpen = ref(false);

function changeTheme() {
  ThemeService.setPreference(themePreference.value);
}
const departments: Ref<{ code: string; name: string }[]> = ref([]);

const roleLabel = computed(() => {
  const a = loggedAdmin.value as any;
  if (a.isNationalAdmin) return "Administrateur général";
  if (a.isOperator) return "Technicien";
  return "Administrateur régional";
});

const deployedAt = computed(() => {
  const value = (loggedAdmin.value as any).deployedAt;
  return value ? UtilityServices.formatDate(value) : "";
});

const perimeterNames = computed(() => {
  const codes: string[] = (loggedAdmin.value as any).departmentCodes ?? [];
  const byCode = new Map(departments.value.map((d) => [d.code, d.name]));
  return codes.map((code) => (byCode.has(code) ? code + " — " + byCode.get(code) : code));
});

const Toast = useToast();

onMounted(async () => {
  departments.value = await BackendService.backendGet("/v1/referential/departments");

  try {
    loggedAdmin.value = await BackendService.backendGet("/v1/admin/check");
  } catch (error) {
    Toast.open({
      message: "Vous n'êtes plus connecté\u00B7e",
      type: "is-danger"
    });
    router.push("/login");
  }
});

async function doLogout() {
  await BackendService.backendPost("/v1/admin/logout");
  router.push("/login");
}
</script>

<style lang="less">

.deployed-at {
  margin-top: 0.35rem;
  font-size: 0.8rem;
  color: #6b7780;
}

.logo {
  height: 52px;
}

.logo-dark {
  display: none;
}

:root[data-theme="dark"] {
  .logo-light {
    display: none;
  }

  .logo-dark {
    display: block;
  }
}

.navbar {
  position: sticky;
  top: 0;
  box-shadow: 0 1px 20px 3px #1e9bc411;
}

a.navbar-item:focus,
a.navbar-item:focus-within,
a.navbar-item:hover,
a.navbar-item.is-active,
.navbar-link:focus,
.navbar-link:focus-within,
.navbar-link:hover,
.navbar-link.is-active {
  color: @pelorous !important;
}

.navbar-link:not(.is-arrowless)::after {
  border-color: @pelorous !important;
}

.buttons {
  margin-right: 10px;
}

.theme-choice {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.logged-admin {
  align-items: center;
  justify-content: center;
  display: flex;
  gap: 10px;
  cursor: pointer;

  &:hover {
    color: @pelorous;
  }
}

.user-dropdown-wrapper-responsive {
  display: none;
}

.help-link {
  display: flex;
  gap: 10px;
}

@media (max-width: 1024px) {
  .user-dropdown-wrapper,
  .help-link .icon {
    display: none;
  }

  .user-dropdown-wrapper-responsive {
    display: block;
  }
}
</style>
