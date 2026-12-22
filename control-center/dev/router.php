<?php
declare(strict_types=1);
// Only for PHP's local development server. Nginx production uses deploy/nginx.conf.example.
$path = parse_url($_SERVER['REQUEST_URI'], PHP_URL_PATH);
if ($path === '/assets/InterVariable.woff2') return false;
if (in_array($path, ['/assets/consumer.css', '/assets/experience.css', '/assets/customer-hub.js', '/assets/connection-center.js', '/assets/workspace-search.js'], true)) return false;
if ($path === '/assets/studio.css') return false;
if (preg_match('~^/assets/portal-[0-9]+\.[0-9]+\.[0-9]+/[a-z0-9-]+\.(js|css)$~D', $path)) return false;
if(in_array($path,['/assets/dashboard.js','/assets/renewal-checkout.js','/assets/renewal-checkout.css','/assets/renewals-settings.js'],true))return false;
if (in_array($path, ['/assets/app.js', '/assets/app.css','/assets/compact.css', '/assets/layout-editor.js','/assets/device-workspace.js','/assets/workspace-library.js','/assets/workspace.css','/assets/app-branding.js','/assets/trial-workspace.js','/assets/trial-setup.js','/assets/trial-self-service.js'], true)) return false;
require dirname(__DIR__) . '/public/index.php';
