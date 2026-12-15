# Framed Ultra (Xiaomi 15 Ultra)

Instrumento óptico minimalista a **120 Hz** con óptica Leica, Director IA con **Gemini 4**, mira espacial 3D con háptica progresiva y cuarto oscuro acelerado por GPU (**AGSL** + LUTs `.cube`).

---

## 1. Descargar `framed-ultra-release` directo en tu Xiaomi 15 Ultra

1. Abre el navegador de tu teléfono y entra a la pestaña **Actions** del repositorio:
   `https://github.com/andresjuarezz/Framed-Ultra/actions`
2. Toca la ejecución más reciente de **Framed Ultra Android CI** que tenga palomita verde (`✓`).
3. Baja hasta la sección **Artifacts**.
4. Toca **`framed-ultra-release`** para descargar el archivo ZIP (contiene `app-release.apk`).
5. Abre el ZIP desde la app **Archivos / Gestor de archivos** de HyperOS para extraer `app-release.apk`.

---

## 2. Instalar en HyperOS

1. Toca el archivo `app-release.apk` extraído.
2. Si HyperOS muestra el aviso de seguridad, toca **Ajustes** -> activa **Permitir de esta fuente** para tu gestor de archivos y confirma la instalación.
3. Al abrir **Framed Ultra** por primera vez, acepta el permiso de **Cámara** (si lo rechazaste, puedes activarlo luego desde el botón **Abrir Ajustes** que aparece en pantalla).

> **Opcional (por cable USB desde Windows):** si tienes conectado tu Xiaomi 15 Ultra con *Depuración USB* e *Instalar vía USB* activados, puedes ejecutar `.\scripts\deploy-usb.ps1 -ApkPath "ruta\a\app-release.apk"`.

---

## 3. Pegar tu API Key de Gemini y elegir modelo Gemini 4

1. En el visor principal, toca el botón **Ajustes** (esquina superior derecha).
2. Copia tu clave de Google AI Studio y toca **Pegar portapapeles** (se guarda cifrada en el almacenamiento privado DataStore del teléfono; nunca en el código fuente).
3. Toca el botón dorado **Detectar modelos Gemini 4**:
   - Verás la prueba de conexión con la latencia real en milisegundos (`ms`).
   - Los modelos **Gemini 4** aparecen primero en la lista:
     - **Hydrogen / Neon** (`Rápido`): recomendados para fotografía callejera por su baja latencia.
     - **Carbon** (`Máxima precisión`): recomendado cuando quieres análisis compositivo más profundo.
   - Si alguna vez necesitas probar un ID distinto, escríbelo en **Modelo manual de respaldo**.
4. Elige tu **Estilo del Director** favorito (*Leica Street*, *Architectural Geometry*, *Intimate Portrait*, *Cinematic Noir* o *Natural Documentary*) y regresa al visor con **← Visor**.

---

## 4. Cómo disparar con el Director 3D

1. En el visor libre, elige tu focal Leica (`14 · 23 · 35 · 70 · 100 · 200`) o toca la escena para enfocar y desliza verticalmente para ajustar **EV**.
2. Toca **✨** para escanear la escena y recibir **3 encuadres ocultos** calibrados hasta `200mm`.
3. Toca la caja que prefieras y sigue la **mira 3D** y los pulsos hápticos hasta que el anillo pase a **verde esmeralda** (`LOCKED`). Con **AUTO ON** disparará automáticamente al encajar.
4. Toca la miniatura inferior izquierda para abrir el **Cuarto Oscuro** (películas, LUTs `.cube`, luz, marcos editoriales EXIF, guardar en `DCIM/FramedUltra/Exports` o compartir).
