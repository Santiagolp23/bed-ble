# Hub test bed v0.1.148 (paso 8a)
Proyecto: bed · Spec: 024 · Ronda: 1 · Resultado: ENTREGAR CON NOTAS · Duración: 45 · Bloqueantes: -
Version 0.1.148 (148) · Commit: 3b4067e (main del worker; no comprobé que los APK salgan de él) · Target: A06 + cama SIMULADA (perfil device-mobile) · 14/12 14:51–15:27 (más 8 min el 13/12, cuando el teléfono estaba bloqueado) · Video: `hub\c\c1-*.mp4`, `c2-*`, `c3-*`, `font-*` y `bed-sim-*.mp4` de cada suite.
No se abrió la app real ni se tocó la cama. Todos los toques y teclas de los charters comprobaron antes que la sim fuera `topResumedActivity`: 0 abortos. Toques físicos en el cristal (getevent, event7): 0 en las dos suites y 0 en los 4 charters.

Nada de 0.1.148 falló. ENTREGAR CON NOTAS solo porque siguen abiertas notas anteriores y aparecieron 2 nuevas que no bloquean.

## Versión
- bed-debug 0.1.148 (`dev.santi.bed`), bed-sim 0.1.148-sim, bed-sim-test 0.1.148 (manifest, versionCode 148). Instalada en el A06: la sim 0.1.148-sim. La app real sigue en 0.1.135; no la toqué.
- bed-debug no tiene receptor FAULT. Manifest sin él, y en los dex 0 apariciones de `sim.FAULT`, `busy_ms`, `drop_ms`, `SimFaults`, `busyFor`, `dropLink`; en bed-sim están en `classes4.dex`. `FakeBed` aparece en bed-debug igual que en 0.1.135 (`-prev`): no es nuevo. No comprobé el certificado (no tengo apksigner).

## Suite automática
- ReleaseStopSimTest: PASS 7/7 (`20261214-145116-ReleaseStopSimTest\`).
- Suite completa: PASS 77/77 (`20261214-145515\`), 0 toques físicos.
- STOP con el Bluetooth ocupado, límite 100 ms [source: ha-adjustable-bed smartbed.md, spec 011]; peor caso en ms [measured: A06 sim, clase sola / suite completa]: soltar 33/31 (n=3) · uno de dos 30/20 (n=3) · el último de dos 8/30 (n=3) · 3.er dedo 22/15 (n=3) · tope 60 s 13/12 (n=1) · Inicio 16/7 (n=2). En todos, 0 tramas de motor entre el fin y el STOP.
- Sin ocupado (suite completa): soltar → STOP peor 11 ms (n=24) · uno de dos → siguiente trama 11 ms (n=6) · el último de dos 8 ms (n=6).

## Charters (todo [measured: A06 sim, `hub\c\*.view`, análisis `hub\an.py`])
| Qué probé | Resultado |
|---|---|
| C1 soltar / uno de dos / el último de dos / 3.er dedo, ocupado 60, 500, 2000 y 9000 ms (16 pruebas) | 16 de 16: STOP a 1–27 ms de liberarse el enlace, 0 tramas de motor entre medio, dedos que siguen puestos no mueven. Con 60 ms el enlace ya estaba libre al soltar (la orden de ocupado llega ~90 ms tarde): STOP a 2–3 ms. En "uno de dos 60 ms" la otra tecla siguió moviendo, que es lo correcto con el enlace libre |
| C1 teclas durante el reintento (ocupado 6 s: tocar Bajar cabeza, TV/PC y mantener Subir pies hasta después de liberarse) ×3 | 3 de 3: las tres se descartan (`drop ... why=parar-pending`). El dedo que sigue puesto cuando se libera no mueve. Solo STOP sale a 7–10 ms de liberarse |
| C1 PARAR durante el reintento (ocupado 5 s) ×3 | 3 de 3: sale lo de PARAR (STOP + masaje-apagado + STOP) a 9–15 ms de liberarse |
| C2 Inicio justo al soltar, ocupado 60 ms / 2 s ×2 / 9 s ×2, vuelta a 3–4 s | 5 de 5: STOP es la primera trama al volver (2 ms tras recuperar el foco) o a 4–20 ms de liberarse si se libera después de volver. 0 tramas de motor |
| C2 tope de 60 s con ocupado 2 s | STOP a 15 ms de liberarse, 0 tramas de motor tras el último HEAD_UP (59,75 s) |
| C2 tope de 60 s con ocupado 13 s | "No se pudo parar" a ~10,2 s del tope, nada enviado después, aunque el dedo siguió puesto 5 s más con el enlace libre |
| C3 ocupado 12 y 13 s: soltar, uno de dos, 3.er dedo, Inicio (vuelta a 3 s) | 6 de 6: "No se pudo parar" a 10,0 s del fin (10,005–10,027 s), ningún STOP ni trama después, ni siquiera cuando el enlace se libera a 12–13 s. El siguiente toque mueve y quita el aviso |
| C3 tocar el aviso | Es PARAR: sale STOP + masaje-apagado y el aviso se va |
| C3 uso normal: 20 pulsaciones cortas, 5 PARAR, dos teclas, TV/PC | 0 "No se pudo parar" falsos; todas mueven/paran |
| Sin "No se pudo enviar la orden. Se detuvo todo." durante el reintento | No aparece a los 5 s de ocupado (`r12000-5s.png`, `r13000-5s.png`) ni a los 10 s |
| Fuente 0.9 / 1.0 / 1.3 | Se lee entero dentro de PARAR, en rojo sobre blanco, sin cortes; ninguna tecla se mueve (`font-*.png`). Aparece a 10,0 s en las tres |

Mejor captura: `hub\c\hub\font-1.0.png` (también `cap13.png`, `h13.png`, `font-1.3.png`).

## Cobertura
- PROBADO: AC-127, AC-128, AC-129, AC-130, AC-131; H-12 (puntos 1–4) en la cama simulada.
- NO PROBADO: A-76, de la que depende H-12: que la caja real pare con el enlace ocupado (no cortado). Está fuera por la firma; solo lo prueba el dueño en la cama real desde el Pixel. La entrega debe ponerlo primero. Tampoco probé pantalla apagada ni foco perdido con ocupado (solo Inicio), ni que Android mate la app durante el reintento.

## Notas
1. (nueva) Cuando el tope de 60 s acaba la mantenida y el dedo sigue puesto, la tecla sigue azul ("pulsada") aunque ya no mueve (`cap13.png`). Es cosmética; decide el dueño.
2. (abierta, ahora también para el STOP al soltar) Durante los 10 s de reintento la pantalla no dice nada (`r13000-5s.png`). Es lo que pide la spec; decide el dueño.
3. (nueva, inofensiva) A veces salen 2–3 STOP seguidos tras el primero (Inicio con ocupado 60 ms; 3.er dedo con ocupado 60 ms).
4. (abierta) Tramas de motor mientras se entregaba el UP: 2 de 24 en StopLatencyTest (antes 1 de 24).
5. (abierta) El log da la vuelta: 33 de 77 `started:` en la suite completa. Las medidas de arriba sí están (MEASURE).
6. (abierta) Botón de encendido → STOP peor 241 ms [measured: n=6]; solo informativo (AC-42).
7. (abiertas) Guarda del teléfono no vista actuar; un ANR recuperado puede acabar en PASS; Circle to Search al mantener Inicio; contraste de "enciende el masaje"; AC-53 y cortes con dos teclas solo en JVM; luz atrasada tras PARAR.
8. (nueva, entorno) El A06 tenía carga media ~28 (`uptime`) durante toda la prueba. Aun así, todo quedó dentro del límite.
- Cerrada: nota 1 de 0.1.112 (el STOP que no es PARAR se perdía con el Bluetooth ocupado). En la cama simulada ya llega.

Deuda de prueba: `MultiHoldTest` ACTION_MOVE rechazado (0.1.135, confirmada, `proof/test-debt.md`): no reapareció (77/77). HoldTest FOOT_DOWN (0.1.93): no reapareció.
Deuda (por confirmar): ninguna nueva. HoldTest FOOT_UP 15s (0.1.112) no reapareció.
Avisos: AC-40 posición final en pantalla 501 ms [measured: n=1, suite completa] frente a 400 ms [assumption].

Textos nuevos: "No se pudo parar" (dentro de PARAR, rojo sobre blanco).

Teléfono al terminar: stay_on 0, fuente 0.9, tema oscuro y animaciones 0.5 (como estaban), sim cerrada, app real sin abrir, pantalla apagada (Dozing).
