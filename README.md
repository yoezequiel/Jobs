# Jobs

Plugin de trabajos para Paper, pensado para que trabajar no sea solo repetir una acción. Cada trabajo paga por lo que hacés, pero el servidor cambia alrededor: mercado de oferta y demanda, rachas, momentos especiales, encargos que rotan y un objetivo semanal de todo el servidor. Idiomas: español e inglés.

## Trabajos
Minero, Leñador, Granjero, Cazador, Pescador y Constructor. Cada jugador puede tener hasta 2 a la vez; cambiar tiene un tiempo de espera. Todo se configura en `trabajos.yml`.

## Funciones
- **Pago agrupado:** cada acción da experiencia al momento y el dinero llega cada 60 s en la barra de acción.
- **Mercado vivo:** el trabajo que hace mucha gente paga un poco menos y el que no hace nadie, más. Con poca gente el efecto es menor.
- **Racha:** trabajar sin parar sube un multiplicador hasta x1,5; si parás, se pierde de a poco.
- **Cansancio:** la primera hora de trabajo del día paga completo y después baja hasta un 30 %.
- **Bonus del día:** un trabajo y un tipo de bloque o mob pagan doble, igual para todos.
- **Momentos especiales**, al azar mientras trabajás: Veta rica, Árbol dorado (doble drop), Cosecha perfecta, Presa marcada (un mob brilla y vale más), Cardumen (pesca rápida) e Inspiración.
- **Encargos:** 3 por trabajo que rotan cada 4 horas, con dinero, experiencia e ítems. Son de acciones, nunca de entregar ítems, para que no se completen comprando.
- **Talentos:** cada 10 niveles se elige una de dos opciones (pociones, doble drop, más dinero, más experiencia, pesca rápida, menos hambre…).
- **Prestigio:** al nivel máximo se vuelve a nivel 1 con una estrella permanente que da dinero extra.
- **Objetivo comunitario semanal:** si el servidor lo cumple, todos cobran más durante 48 h y quien aportó recibe un premio.
- **Rankings** por trabajo y general, y tags para chat o TAB con el trabajo, el nivel y las estrellas.
- Menús de clic simple que funcionan igual en Java y en Bedrock.

## Anti-trampas
- Los bloques colocados por jugadores, los que forman los generadores de agua y lava y los movidos por pistones no pagan al romperse. La marca se guarda en los datos del propio chunk.
- Los cultivos pagan solo maduros.
- Los mobs de spawner, huevos, crianza, comandos y portales del Nether no pagan.
- Lo construido paga si sigue en pie a los 5 minutos, y una sola vez por lugar.
- Quien está quieto (sin mover la vista ni caminar) más de 90 s no cobra.
- Hay mundos desactivados, como el de las arenas de duelos.

## Instalación
1. Copia `Jobs-1.0.0.jar` en `plugins/`. Necesita una economía con Vault (Vault o VaultUnlocked). PlaceholderAPI es opcional.
2. Reinicia el servidor.
3. Ajusta los archivos de `plugins/Jobs/` y usa `/trabajos admin recargar`.

Funciona en Paper 1.21.4 o superior y se comprobó contra Paper 26.4.

## Comandos
Los subcomandos funcionan siempre en español y en inglés, sin importar el idioma elegido.

| Comando | Qué hace |
|---|---|
| `/trabajos` o `/jobs` | Abre el menú |
| `/trabajos unirse <trabajo>` · `/jobs join <job>` | Unirse a un trabajo |
| `/trabajos salir <trabajo>` · `/jobs leave <job>` | Salir (pide confirmación) |
| `/trabajos encargos` · `/jobs contracts` | Tablón de encargos |
| `/trabajos comunidad` · `/jobs community` | Objetivo semanal |
| `/trabajos top [trabajo]` | Rankings |
| `/trabajos admin recargar` · `reload` | Recarga la configuración |
| `/trabajos admin idioma <es\|en>` · `language` | Cambia el idioma |
| `/trabajos admin nivel <jugador> <trabajo> <nivel>` · `level` | Cambia el nivel |
| `/trabajos admin xp <jugador> <trabajo> <cantidad>` | Da experiencia |
| `/trabajos admin momento <jugador> <trabajo>` · `moment` | Fuerza un momento especial |
| `/trabajos admin comunidad-completar` · `complete-community` | Completa el objetivo semanal |
| `/trabajos admin guardar` · `save` | Guarda los datos |

Permisos: `jobs.use` (todos) y `jobs.admin` (OP; también saltea la espera para cambiar de trabajo).

## Configuración
| Archivo | Contenido |
|---|---|
| `config.yml` | Idioma, máximo de trabajos, tiempos, racha, cansancio, mercado, curva de experiencia, prestigio, premios por nivel |
| `trabajos.yml` | Trabajos: pagos `[dinero, xp]` (con comodines como `*_LOG`), talentos, momento especial y bonus del día |
| `encargos.yml` | Encargos por trabajo y cada cuánto rota el tablón |
| `comunidad.yml` | Objetivos semanales y su premio |
| `lang/es.yml`, `lang/en.yml` | Todos los mensajes y menús en MiniMessage |

Los textos de trabajos, talentos, encargos y objetivos pueden ser uno solo o uno por idioma: `nombre: {es: "Minero", en: "Miner"}`.

## Placeholders
| Placeholder | Valor |
|---|---|
| `%jobs_tag%` / `%jobs_tag_mm%` / `%jobs_tag_plain%` | Trabajo elegido para mostrar, con nivel y estrellas (con `&`, MiniMessage o texto) |
| `%jobs_tags%` | Todos los trabajos activos con su nivel |
| `%jobs_level_<trabajo>%`, `%jobs_xp_<trabajo>%`, `%jobs_xp_need_<trabajo>%`, `%jobs_prestige_<trabajo>%` | Progreso en un trabajo |
| `%jobs_active%`, `%jobs_active_count%` | Trabajos activos |
| `%jobs_combo%`, `%jobs_fatigue%`, `%jobs_earned_today%`, `%jobs_pending%`, `%jobs_moment%` | Jornada actual |
| `%jobs_daily%`, `%jobs_market_<trabajo>%` | Bonus del día y mercado |
| `%jobs_community_name%`, `_progress%`, `_total%`, `_percent%`, `_boost%` | Objetivo comunitario |
| `%jobs_top_<trabajo\|general>_<1-10>_<name\|value>%` | Rankings |

## Compilar
```
./gradlew build
```
El jar queda en `build/libs/`. La compilación también comprueba el código contra la última API de Paper.
