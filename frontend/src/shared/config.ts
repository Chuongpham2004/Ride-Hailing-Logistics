/** Build-time settings (Vite env, see .env.example); defaults match the local dev setup. */
export const config = {
  apiUrl: import.meta.env.VITE_API_URL ?? 'http://localhost:8080',
  wsUrl: import.meta.env.VITE_WS_URL ?? 'ws://localhost:8085/ws',
  mapStyleUrl: import.meta.env.VITE_MAP_STYLE_URL ?? 'https://tiles.openfreemap.org/styles/liberty',
  geocoderUrl: import.meta.env.VITE_GEOCODER_URL ?? 'https://photon.komoot.io',
  reverseGeocoderUrl: import.meta.env.VITE_REVERSE_GEOCODER_URL ?? 'https://nominatim.openstreetmap.org',
  /** Where each actor's app is served: one origin (port) each, so their sessions never mix. */
  appUrls: {
    customer: import.meta.env.VITE_CUSTOMER_APP_URL ?? 'http://localhost:5173',
    driver: import.meta.env.VITE_DRIVER_APP_URL ?? 'http://localhost:5174',
    admin: import.meta.env.VITE_ADMIN_APP_URL ?? 'http://localhost:5175',
  },
} as const;
