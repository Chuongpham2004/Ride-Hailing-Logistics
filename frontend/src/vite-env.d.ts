/// <reference types="vite/client" />

interface ImportMetaEnv {
  readonly VITE_API_URL?: string;
  readonly VITE_WS_URL?: string;
  readonly VITE_MAP_STYLE_URL?: string;
  readonly VITE_GEOCODER_URL?: string;
  readonly VITE_REVERSE_GEOCODER_URL?: string;
  /** Set by the build mode: which actor's app this is. */
  readonly VITE_APP_AREA?: string;
  readonly VITE_CUSTOMER_APP_URL?: string;
  readonly VITE_DRIVER_APP_URL?: string;
  readonly VITE_ADMIN_APP_URL?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
