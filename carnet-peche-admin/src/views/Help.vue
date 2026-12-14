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
  <div
    id="help"
    ref="document"
  >

    <b-button
      type="is-primary"
      @click="exportToPDF"
      class="export-button"
    >
      Télécharger en PDF
    </b-button>


    <div id="help-content">
      <div class="intro">
        <h1>Aide à l'utilisation du back-office de Carnet de pêche</h1>
        <p>
          Cette page d'aide propose un mémo des fonctionnalités essentielles du back-office.<br />
        </p>
      </div>
      <ul id="toc" />

      <h2>Autorisations par type d'administrateur</h2>
      <table>
        <thead>
          <tr>
            <td></td>
            <td></td>
            <td>Administrateurs régionaux</td>
            <td>Administrateurs nationaux</td>
          </tr>
        </thead>
        <tbody>
          <tr>
            <th rowspan="3">Référentiels</th>
            <th>Espèces</th>
            <td></td>
            <td><b-icon
                icon="check"
                size="is-medium"
              ></b-icon></td>
          </tr>
          <tr>
            <th>Météo</th>
            <td></td>
            <td><b-icon
                icon="check"
                size="is-medium"
              ></b-icon></td>
          </tr>
          <tr>
            <th>Techniques de pêche</th>
            <td></td>
            <td><b-icon
                icon="check"
                size="is-medium"
              ></b-icon></td>
          </tr>
          <tr>
            <th>Paramétrage</th>
            <th>Maillages et tailles maximales</th>
            <td>
              <b-icon
                icon="check"
                size="is-medium"
              ></b-icon>
              (restreint aux lacs de l'administrateur)
            </td>
            <td><b-icon
                icon="check"
                size="is-medium"
              ></b-icon></td>
          </tr>
          <tr>
            <th rowspan="3">Documentations</th>
            <th>Pages éditoriales</th>
            <td></td>
            <td><b-icon
                icon="check"
                size="is-medium"
              ></b-icon></td>
          </tr>
          <tr>
            <th>En téléchargement</th>
            <td></td>
            <td><b-icon
                icon="check"
                size="is-medium"
              ></b-icon></td>
          </tr>
          <tr>
            <th>Communications</th>
            <td>
              <b-icon
                icon="check"
                size="is-medium"
              ></b-icon>
              (restreint aux lacs de l'administrateur)
            </td>
            <td><b-icon
                icon="check"
                size="is-medium"
              ></b-icon></td>
          </tr>
          <tr>
            <th>Base de données</th>
            <th></th>
            <td></td>
            <td><b-icon
                icon="check"
                size="is-medium"
              ></b-icon></td>
          </tr>
          <tr>
            <th>Utilisateurs</th>
            <th></th>
            <td></td>
            <td><b-icon
                icon="check"
                size="is-medium"
              ></b-icon></td>
          </tr>
          <tr>
            <th>Administrateurs</th>
            <th></th>
            <td>
              <b-icon
                icon="check"
                size="is-medium"
              ></b-icon>
              (<b>Uniquement si l'administrateur dispose du droit de gestion des administrateurs</b>, et restreint aux
              lacs de l'administrateur)
            </td>
            <td><b-icon
                icon="check"
                size="is-medium"
              ></b-icon></td>
          </tr>
        </tbody>
      </table>

      <h2>Ajouter une espèce <span class="nationalAdmin">Administrateurs nationaux</span></h2>
      <!-- <div class="regionalAdmin">Administrateurs régionaux</div> -->
      <p>
        L'ajout d'une espèce se fait dans un écran dédié, accessible à partir du menu principal :
        <b-navbar-dropdown
          label="Référentiels"
          :active="true"
        >
          <b-navbar-item
            tag="router-link"
            :to="{ name: 'species' }"
            :active="true"
          >
            Espèces
          </b-navbar-item>
          <b-navbar-item
            tag="router-link"
            :to="{ name: 'weathers' }"
          >
            Météo
          </b-navbar-item>
          <b-navbar-item
            tag="router-link"
            :to="{ name: 'techniques' }"
          >
            Techniques de pêche
          </b-navbar-item>
        </b-navbar-dropdown>

        Cet écran présente un tableau contenant toutes les espèces existantes dans Carnet de pêche.

        Un bouton <b>Nouveau</b> est suité en bas à droite de la page pour accéder au formulaire d'ajout d'une espèce.
        <img
          class="screen-capture"
          src="/img/help/create-specie-form.png"
          alt="Formulaire de création d'une espèce"
        />
      </p>

    </div>
  </div>
</template>

<script setup lang="ts">
import html2pdf from "html2pdf.js";
import { onMounted } from "vue";

onMounted(generateTableOfContent);

function generateTableOfContent() {
  const allH2Tags = document.getElementsByTagName('h2');
  let toc = "";

  Object.keys(allH2Tags).forEach((el) => {
    allH2Tags[el].id = "toc-" + el;
    console.log(allH2Tags[el]);
    toc += "<li><a href=#" + allH2Tags[el].id + ">" + allH2Tags[el].firstChild.textContent + "</a></li>"
  })
  document.getElementById("toc")!.innerHTML = toc;
}

async function exportToPDF() {
  const content = document.getElementById("help-content");

  if (!content) return;

  content.classList.add('print');
  await html2pdf(content, {
    margin: 20,
    filename: "Carnet-de-peche-aide.pdf",
    image: { type: 'jpeg', quality: 1 },
    pagebreak: { mode: "css", before: "h2" },
    jsPDF: { format: 'a4', orientation: 'landscape' }
  });
  content.classList.remove('print');
}
</script>

<style scoped lang="less">
.only-print {
  display: none;
}

.export-button {
  margin: 20px auto;
}

h2 {
  padding-top: 3.25rem;
  margin-bottom: 1rem;
  font-size: 24px;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  border-bottom: 1px solid #888;
}

#toc {
  padding: 15px 50px;
  margin-top: 20px;
  background-color: #EEE;
  list-style: circle;

  :deep(li) {
    margin-bottom: 5px;

    a {
      color: #888;
      font-weight: bold;

      &:hover {
        color: @terra-cotta;
      }
    }
  }
}

#help-content {
  .navbar-item.has-dropdown {
    margin: 20px auto;
    width: fit-content;
    display: flex;
    flex-direction: column;

    .navbar-item.is-active {
      background-color: @pelorous;
      color: white !important;
    }
  }

  :deep(.navbar-dropdown) {
    position: relative;
    display: block !important;
  }

  .screen-capture {
    margin: 20px auto;
    display: block;
    padding: 5px;
    border: 1px solid #eee;
  }

  .nationalAdmin,
  .regionalAdmin {
    padding: 3px 20px;
    border-radius: 5px;
    font-size: 1rem;
    font-weight: bold;
    background-color: #ff8787;
    color: #4d0f0f;

    &:first-of-type {
      margin-left: auto;
      margin-right: 15px;
    }
  }

  .regionalAdmin {
    background-color: #ffe3e3;
    color: #c92a2a;
  }

  p {
    clear: both;
  }

  table {
    tbody {
      tr {
        border-bottom: 1px solid #ccc;
      }
    }

    td,
    th {
      padding: 3px 15px;
      vertical-align: middle;
      max-width: 30vw;
    }
  }

  .print {
    .intro {
      display: flex;
      height: 100%;
      width: 100%;
      align-items: center;
      justify-content: center;
    }

    .only-print {
      display: initial;
    }
  }
}

@media (min-width: 768px) {
  #help {
    max-width: 80%;
    text-align: justify;
  }

  .export-button {
    position: absolute;
    right: 40px;
    top: 80px;
    z-index: 2;
  }

  #toc {
    position: fixed;
    right: 0;
    top: 140px;
    width: 20%;
  }
}
</style>
