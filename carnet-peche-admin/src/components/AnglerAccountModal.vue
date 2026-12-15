<!--
  #%L
  Carnet de pêche :: Admin
  %%
  Copyright (C) 2019 - 2026 INRAE - UMR CARRTEL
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
  <b-modal v-model="active" has-modal-card trap-focus aria-role="dialog" aria-modal>
    <form class="modal-card angler-card" @submit.prevent="create">
      <header class="modal-card-head">
        <p class="modal-card-title">Ajouter un pêcheur bêta-testeur</p>
        <button type="button" class="delete" aria-label="Fermer" @click="active = false" />
      </header>

      <section class="modal-card-body">
        <b-field label="E-mail">
          <b-input v-model="email" type="email" required />
        </b-field>
        <b-field grouped>
          <b-field label="Prénom" expanded>
            <b-input v-model="firstName" required />
          </b-field>
          <b-field label="Nom" expanded>
            <b-input v-model="lastName" />
          </b-field>
        </b-field>
        <b-field label="Mot de passe" message="6 caractères minimum, à transmettre au pêcheur.">
          <b-input v-model="password" type="password" password-reveal required minlength="6" />
        </b-field>
        <b-notification v-if="error" type="is-danger" :closable="false">{{ error }}</b-notification>
      </section>

      <footer class="modal-card-foot angler-actions">
        <b-button @click="active = false">Annuler</b-button>
        <b-button type="is-primary" native-type="submit" icon-left="account-plus" :loading="creating">
          Créer le compte
        </b-button>
      </footer>
    </form>
  </b-modal>
</template>

<script setup lang="ts">
import BackendService from "@/services/BackendService";
import { useToast } from "buefy";
import { ref, watch } from "vue";

/**
 * Formulaire de création d'un seul compte pêcheur bêta-testeur, sans passer
 * par l'import CSV : mêmes règles qu'une ligne « pecheur » du fichier.
 */

const active = defineModel<boolean>("active", { default: false });
const Toast = useToast();

const email = ref("");
const firstName = ref("");
const lastName = ref("");
const password = ref("");
const error = ref("");
const creating = ref(false);

watch(active, (isActive) => {
  if (isActive) {
    email.value = "";
    firstName.value = "";
    lastName.value = "";
    password.value = "";
    error.value = "";
  }
});

/** Crée le compte, ou affiche le motif du refus (saisie invalide, compte existant). */
async function create() {
  creating.value = true;
  error.value = "";
  try {
    const result = await BackendService.backendPost("/v1/admin/accounts/angler", {
      email: email.value,
      firstName: firstName.value,
      lastName: lastName.value,
      password: password.value,
    });
    Toast.open({ message: `${result.message} : ${result.email}`, type: "is-success" });
    active.value = false;
  } catch (err: any) {
    error.value = err?.content?.message ?? "Le compte n'a pas pu être créé (réessayer).";
  } finally {
    creating.value = false;
  }
}
</script>

<style scoped lang="less">
.angler-card {
  width: min(560px, calc(100vw - 32px));
  border-radius: 8px;
}

.angler-actions {
  justify-content: flex-end;
  gap: 0.5rem;
}
</style>
