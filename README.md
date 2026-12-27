# Facturador Obrador para Android

Aplicación privada de facturación para **Obrador Belis**: clientes, productos,
importación de los JSON del PC, facturas simplificadas y tickets en PDF de
80 mm, y envío por WhatsApp o correo.

## Actualizaciones automáticas con F-Droid

Este repositorio publica la app como un **repositorio propio de F-Droid**
alojado en GitHub Pages:

`https://ivaanjc.github.io/facturador-obrador-android/repo`

El flujo es automático. Cada vez que se sube un cambio de la app a la rama
`main`, GitHub Actions:

1. Compila el APK.
2. Lo firma con la clave de producción guardada en los secretos del repo.
3. Regenera el índice firmado de F-Droid (`fdroid update`).
4. Publica el resultado en GitHub Pages.

El `versionCode` se genera automáticamente (`200000 + número de ejecución`),
así que cada publicación cuenta como actualización aunque no se cambie la
versión a mano. Conviene subir el `versionName` en `app/build.gradle` cuando
el cambio sea importante, para que se vea en la ficha.

### En el móvil

1. Instalar **F-Droid**.
2. Escanear el QR de la web del repositorio y aceptar añadirlo.
3. Instalar **Facturador Obrador** desde F-Droid (importante: la primera
   instalación debe ser desde F-Droid, no desde un APK suelto).
4. En F-Droid, activar las **actualizaciones automáticas** en Ajustes.

En Android 12 o superior, F-Droid puede instalar las actualizaciones de las
apps que él mismo instaló sin pedir confirmación cada vez, así que la app se
actualiza sola en segundo plano y F-Droid avisa con una notificación. En
versiones anteriores de Android, F-Droid avisa y hay que tocar "Actualizar".

## Configuración inicial del repositorio (una sola vez)

1. **GitHub Pages**: en *Settings → Pages*, elegir *Source: GitHub Actions*.
2. **Secretos**: en *Settings → Secrets and variables → Actions*, crear:
   - `APP_KEYSTORE_BASE64` — clave de firma de la app en base64.
   - `APP_KEYSTORE_PASSWORD`, `APP_KEY_ALIAS`, `APP_KEY_PASSWORD`.
   - `FDROID_CONFIG_BASE64` — `fdroid/config.yml` en base64.
   - `FDROID_KEYSTORE_BASE64` — `fdroid/keystore.p12` en base64.

   Las claves nunca se suben al repositorio; el `.gitignore` ya las excluye.
   Guarda una copia de seguridad de la clave de la app fuera de GitHub: si se
   pierde, Android no aceptará actualizaciones firmadas con otra clave y
   habría que desinstalar y reinstalar la app.

## Compilar a mano

Requiere JDK 17 y Android SDK con `platforms;android-35` y
`build-tools;35.0.0`:

```bash
./build-apk.sh
```

Sin variables de firma genera un APK de prueba firmado con clave debug.
Para firmar con la clave de producción define `RELEASE_KEYSTORE`,
`RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS` y `RELEASE_KEY_PASSWORD`.
