<?php
// Copy to config.php OUTSIDE public/. Use strong unique secrets.
// Generate the HMAC key with: php -r 'echo bin2hex(random_bytes(32)), PHP_EOL;'
// Generate password hash with: php -r 'echo password_hash(readline("Admin password: "), PASSWORD_DEFAULT), PHP_EOL;'
return [
    'dsn' => 'mysql:host=127.0.0.1;dbname=nailong_analytics;charset=utf8mb4',
    'db_user' => 'nailong_analytics',
    'db_password' => 'CHANGE_ME',
    'hmac_key' => 'CHANGE_ME',
    'admin_user' => 'admin',
    'admin_hash' => 'CHANGE_ME',
    'geoip_db' => '', // optional local GeoLite2-Country.mmdb; no external IP lookup
    'retention_days' => 90,
];
