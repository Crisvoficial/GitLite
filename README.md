# GitLite

Cliente Android **ultraligero, rápido y sobrio** para GitHub, desarrollado íntegramente en **Kotlin** con **Android Views nativas**, `HttpURLConnection` y `org.json`. **Sin Jetpack Compose ni librerías externas**, lo que permite un APK de apenas **~860 KB**.

## Características principales

### Autenticación segura
- Inicio de sesión mediante **Personal Access Token (PAT)** de GitHub (permisos recomendados: `repo`, `workflow` y opcionalmente `delete_repo`).
- Acceso directo al navegador del sistema para generar el token con los permisos preseleccionados.
- Perfil en el menú lateral con **foto (avatar)**, **nombre** y **@usuario**.
- El token se guarda únicamente de forma local en `SharedPreferences (MODE_PRIVATE)`.

### Repositorios y exploración
- Lista de tus repositorios (públicos y privados) con buscador instantáneo.
- **Crear nuevos repositorios** desde la app (nombre, descripción, visibilidad y `README.md` inicial).
- **Editar descripción y privacidad** (público / privado) o **eliminar repositorios** propios.
- Sección **Con estrella** para acceder rápido a tus favoritos.
- **Explorar GitHub**: buscador global de repositorios públicos ordenado por estrellas.
- Vista estilo GitHub web: **README**, **última release** y **barra de lenguajes** con porcentajes.
- Botón **★ / ☆** para marcar o desmarcar cualquier repositorio.

### Explorador y editor de archivos
- Lista de archivos colapsable en la raíz del repositorio y navegación por carpetas.
- Editor de texto integrado con guardado mediante **commit directo** (`Base64` + `sha`).
- Eliminación de archivos y subida/reemplazo desde el almacenamiento del teléfono (`ACTION_OPEN_DOCUMENT`).

### Releases
- Visualización de releases con tag, fecha, notas de la versión y descarga directa de assets/APKs a la carpeta **Descargas**.
- En tus repositorios propios:
  - **Crear y editar releases** (tag, título, descripción y opción *pre-release*) mediante un botón de lápiz dedicado.
  - **Adjuntar archivos** (`.apk`, `.zip`, imágenes, videos, `.exe`, etc.) tanto al crear la release como después.
  - **Eliminar releases** y **eliminar archivos adjuntos** con confirmación.

### GitHub Actions
- Lista de ejecuciones recientes con estado claro (`queued`, `in_progress`, `completed`, `success`, `failure`).
- Re-ejecución de workflows fallidos.
- Visor de **logs por job** con opción para copiar el texto.
- Descarga de artefactos (ZIP con APK) directamente a **Descargas**.

### Interfaz y experiencia de usuario
- Diseño limpio y moderno con **glassmorphism sutil**.
- **Menú lateral deslizable** desde el borde izquierdo con acceso rápido a opciones y repositorios.
- **Deslizar hacia abajo** desde la parte superior para actualizar la pantalla actual.
- **Tema claro / oscuro / sistema** y **selector de color de acento** (azul, rojo, cian, verde lima, rosa coral, naranja y violeta) aplicado de forma discreta a toda la interfaz.
- **Traducción integrada** con Google Translate mediante un botón flotante circular en cada repositorio (sin perder la posición de scroll ni salir de la pantalla) y selector de idioma en el menú lateral.

## Tecnologías
- **Lenguaje:** Kotlin (JVM 17)
- **UI:** Android Views nativas (sin Compose ni AndroidX)
- **Red y datos:** `HttpURLConnection` + `org.json`
- **Compatibilidad:** `minSdk 26` (Android 8.0+) · `targetSdk 34` · `compileSdk 35`

## Compilación
El proyecto utiliza una estructura Gradle estándar lista para compilar con **GitHub Actions** (`.github/workflows/build.yml`) o de forma local con JDK 17 y Android SDK.

## Licencia
Próximamente.
```