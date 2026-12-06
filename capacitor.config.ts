import type { CapacitorConfig } from '@capacitor/cli';

const config: CapacitorConfig = {
  appId: 'site.unifysuite.app',
  appName: 'UnifySuite',
  webDir: 'dist',
  plugins: {
    StatusBar: {
      overlaysWebView: false,
      backgroundColor: '#0F172A',
      style: 'DARK'
    }
  }
};

export default config;
