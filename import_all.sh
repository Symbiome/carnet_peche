#!/bin/bash
# Import hydro France entière, département par département (métropole + DOM/COM).
# Un appel par ligne (plutôt qu'une liste unique passée à import_hydro_france.sh) :
# un département en échec n'interrompt pas les suivants, et le marqueur d'état
# (.hydro_import_state/<dept>.done) rend chaque ligne rejouable sans effet de bord.

./scripts/import_hydro_france.sh ./data 01 02 03 04 05 06 07 08 09 10 11 12 13 14 15 16 17 18 19 2A 2B 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36 37 38 39 40 41 42 43 44 45 46 47 48 49 50 51 52 53 54 55 56 57 58 59 60 61 62 63 64 65 66 67 68 69D 69M 70 71 72 73 74 75 76 77 78 79 80 81 82 83 84 85 86 87 88 89 90 91 92 93 94 95 971 972 973 974 975 976 977 978
