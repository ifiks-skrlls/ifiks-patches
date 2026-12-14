# ifiks Patches — Hito 0.0.2

## Publicación

1. Crear `dev` desde `main` si no existe. Confirmar que Actions está habilitado.
2. Aplicar los cambios sobre `dev` (no sobre `main`). Usar `feat: add HD SMTH test label patch` como mensaje de commit.
3. Revisar Actions > Release. Semantic release genera el número real de versión; una primera pre-release puede ser `1.0.0-dev.1`, no necesariamente `0.0.2`.
4. Confirmar que la release contiene un archivo `.mpp` y que `patches-bundle.json` y `patches-list.json` se generaron en la rama `dev`.
5. Agregar el repositorio como fuente en Morphe Manager, activar pre-releases y actualizar la fuente. Seleccionar el APK 11.6.0 (10049) y activar manualmente `Test app label`.
6. Si la fuente no aparece, comprobar la versión de Manager, los metadatos de dev y el registro de Release. No crear una release manual ni editar los JSON generados.

## Prueba de aceptación

- El bundle compila y Morphe lista HD SMTH 11.6.0.
- El parche está desactivado por defecto; seleccionarlo explícitamente.
- El APK se procesa y se firma correctamente. La etiqueta visible es `HD SMTH (ifiks test)`.
- En un dispositivo/perfil de prueba, abrir la app y navegar por carpetas con archivos descartables.
- No se espera aún ningún cambio en publicidad, filtros ni exclusiones.
- No desinstalar una bóveda real para probar. Exportar y verificar archivos ocultos antes de cualquier migración.

## Estado de verificación

El manifiesto del APK de entrada confirma paquete `com.colure.app.privacygallery`, versión `11.6.0`, código `10049`, aplicación `PGApp_` y actividad `FolderListActivity_`, ambas con la misma etiqueta de recurso. El parche verifica estas condiciones de identidad y los elementos a modificar antes de cambiar las dos etiquetas. La compilación no se pudo ejecutar en el entorno de preparación porque el wrapper no pudo resolver `services.gradle.org`. El MPP y la instalación no han sido probados. Las versiones de dependencias y automatización de releases se conservan del ZIP original.
