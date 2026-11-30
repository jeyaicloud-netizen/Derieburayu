import fs from 'node:fs';
import http from 'node:http';
import path from 'node:path';
import express from 'express';

import * as archiver from 'archiver';

const PORT = 3000;

async function startServer() {
  const app = express();
  const httpServer = http.createServer(app);
  app.disable('x-powered-by');

  app.get('/api/health', (_req, res) => {
    res.json({ ok: true });
  });

  const uploadedApkPath = path.resolve(process.cwd(), 'public', 'ussdcast-bridge.apk');

  app.get('/api/apk-status', (_req, res) => {
    try {
      if (fs.existsSync(uploadedApkPath)) {
        const stat = fs.statSync(uploadedApkPath);
        res.json({
          available: stat.size > 0,
          url: '/api/download-apk',
          sizeBytes: stat.size,
        });
        return;
      }
    } catch {}
    res.json({ available: false, url: '/api/download-apk', sizeBytes: 0 });
  });

  app.post(
    '/api/upload-apk',
    express.raw({ type: '*/*', limit: '25mb' }),
    (req, res) => {
      try {
        const buf = req.body as Buffer;
        if (!Buffer.isBuffer(buf) || buf.length < 100) {
          res.status(400).json({ ok: false, error: 'Empty or invalid APK file' });
          return;
        }
        // Validate ZIP/APK magic bytes (PK\x03\x04)
        if (buf[0] !== 0x50 || buf[1] !== 0x4b || buf[2] !== 0x03 || buf[3] !== 0x04) {
          res.status(400).json({ ok: false, error: 'File must be a valid .apk archive' });
          return;
        }
        fs.mkdirSync(path.dirname(uploadedApkPath), { recursive: true });
        fs.writeFileSync(uploadedApkPath, buf);
        res.json({
          ok: true,
          url: '/api/download-apk',
          sizeBytes: buf.length,
        });
      } catch (err) {
        res.status(500).json({
          ok: false,
          error: err instanceof Error ? err.message : 'Upload failed',
        });
      }
    }
  );

  app.get(['/api/download-apk', '/ussdcast-bridge.apk'], (_req, res) => {
    if (!fs.existsSync(uploadedApkPath)) {
      res.status(404).send('No APK uploaded yet');
      return;
    }
    res.setHeader('Content-Type', 'application/vnd.android.package-archive');
    res.setHeader('Content-Disposition', 'attachment; filename="ussdcast-bridge.apk"');
    res.setHeader('Cache-Control', 'public, max-age=120');
    res.sendFile(uploadedApkPath);
  });

  app.get('/api/download-bridge', (_req, res) => {
    const bridgeDir = path.resolve(process.cwd(), 'android-bridge');
    if (!fs.existsSync(bridgeDir)) {
      res.status(404).send('Android bridge directory not found');
      return;
    }
    res.setHeader('Content-Type', 'application/zip');
    res.setHeader('Content-Disposition', 'attachment; filename=ussdcast-android-bridge.zip');

    const archive = (archiver as any)('zip', { zlib: { level: 9 } });
    archive.on('error', (err: Error) => {
      res.status(500).send({ error: err.message });
    });
    archive.pipe(res);
    archive.directory(bridgeDir, 'android-bridge');
    archive.finalize();
  });

  app.get('/api/main-activity', (_req, res) => {
    const filePath = path.resolve(process.cwd(), 'android-bridge/app/src/main/java/com/derie/bridge/MainActivity.java');
    if (fs.existsSync(filePath)) {
      res.setHeader('Content-Type', 'text/plain; charset=utf-8');
      res.send(fs.readFileSync(filePath, 'utf8'));
    } else {
      res.status(404).send('MainActivity.java not found');
    }
  });

  app.get('/api/manifest', (_req, res) => {
    const filePath = path.resolve(process.cwd(), 'android-bridge/app/src/main/AndroidManifest.xml');
    if (fs.existsSync(filePath)) {
      res.setHeader('Content-Type', 'text/plain; charset=utf-8');
      res.send(fs.readFileSync(filePath, 'utf8'));
    } else {
      res.status(404).send('AndroidManifest.xml not found');
    }
  });

  if (process.env.NODE_ENV !== 'production') {
    const { createServer: createViteServer } = await import('vite');
    const vite = await createViteServer({
      server: {
        middlewareMode: true,
        ws: { server: httpServer },
      },
      appType: 'spa',
    });
    app.use(vite.middlewares);
  } else {
    const distDir = path.resolve(process.cwd(), 'dist');
    app.use(express.static(distDir, { maxAge: '1h' }));
    app.get('*', (_req, res) => {
      const indexHtml = path.join(distDir, 'index.html');
      if (fs.existsSync(indexHtml)) {
        res.sendFile(indexHtml);
      } else {
        res.status(404).send('Build output not found.');
      }
    });
  }

  httpServer.listen(PORT, '0.0.0.0', () => {
    console.log(`Server listening on http://0.0.0.0:${PORT}`);
  });
}

startServer();
