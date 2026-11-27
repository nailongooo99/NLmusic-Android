<?php
declare(strict_types=1);
function settings(): array {
    static $config;
    if ($config !== null) return $config;
    $file = __DIR__ . '/config.php';
    if (!is_file($file)) throw new RuntimeException('Configuration missing');
    $config = require $file;
    if (strlen($config['hmac_key'] ?? '') < 32 ||
        ($config['db_password'] ?? '') === 'CHANGE_ME' ||
        !password_get_info($config['admin_hash'] ?? '')['algo']) {
        throw new RuntimeException('Configuration not initialized');
    }
    return $config;
}
function database(): PDO {
    static $pdo;
    if ($pdo === null) {
        $c = settings();
        $pdo = new PDO($c['dsn'], $c['db_user'], $c['db_password'], [
            PDO::ATTR_ERRMODE => PDO::ERRMODE_EXCEPTION,
            PDO::ATTR_DEFAULT_FETCH_MODE => PDO::FETCH_ASSOC,
            PDO::ATTR_EMULATE_PREPARES => false,
        ]);
        $pdo->exec("SET time_zone = '+00:00'");
    }
    return $pdo;
}
function country_code(): string {
    // Raw network address is used transiently for local country lookup, not stored.
    $ip = $_SERVER['REMOTE_ADDR'] ?? '';
    $db = settings()['geoip_db'] ?? '';
    $autoload = __DIR__ . '/vendor/autoload.php';
    if (!$db || !is_file($db) || !is_file($autoload) || !filter_var($ip, FILTER_VALIDATE_IP)) return 'ZZ';
    try {
        require_once $autoload;
        $reader = new \GeoIp2\Database\Reader($db);
        $code = $reader->country($ip)->country->isoCode ?? 'ZZ';
        $reader->close();
        return preg_match('/^[A-Z]{2}$/D', $code) ? $code : 'ZZ';
    } catch (Throwable $e) { return 'ZZ'; }
}
function bounded_text(mixed $value, int $max): string {
    if (!is_string($value) || !preg_match('//u', $value)) throw new InvalidArgumentException('Invalid field');
    // Bound bytes as well as database characters; reject controls.
    if (strlen($value) > $max * 4 || preg_match('/[\x00-\x1F\x7F]/', $value) ||
        preg_match_all('/./us', $value) > $max) throw new InvalidArgumentException('Invalid field length');
    return $value;
}
function uuid(mixed $v): string {
    if (!is_string($v) || !preg_match('/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/D', $v))
        throw new InvalidArgumentException('Invalid ID');
    return $v;
}
function validate_visit(array $v): array {
    $pages = ['home','playlists','mine','settings','player','search','collection','detail',
        'stats','backup','storage','about','privacy','network','license','disclaimer'];
    if (!in_array($v['page'] ?? '', $pages, true) ||
        !is_int($v['elapsed'] ?? null) || $v['elapsed'] < 0 || $v['elapsed'] > 2147483647 ||
        !is_bool($v['closed'] ?? null) || !is_int($v['sdk'] ?? null) || $v['sdk'] < 33 || $v['sdk'] > 100)
        throw new InvalidArgumentException('Invalid visit');
    return [
        'installation'=>uuid($v['installation'] ?? null),'visit'=>uuid($v['visit'] ?? null),
        'session'=>uuid($v['session'] ?? null),'page'=>$v['page'],'elapsed'=>$v['elapsed'],
        'closed'=>$v['closed'] ? 1 : 0,'sdk'=>$v['sdk'],
        'brand'=>bounded_text($v['brand'] ?? '',60),'model'=>bounded_text($v['model'] ?? '',80),
        'soc_vendor'=>bounded_text($v['soc_vendor'] ?? '',60),'soc'=>bounded_text($v['soc'] ?? '',80),
        'os'=>bounded_text($v['os'] ?? '',30),'app'=>bounded_text($v['app'] ?? '',20),
    ];
}
function query(PDO $db, string $sql, array $args = []): array {
    $stmt = $db->prepare($sql);
    $stmt->execute($args);
    return $stmt->fetchAll();
}
function ingest(PDO $db, array $v, string $country, string $key): void {
    $id = hash_hmac('sha256', $v['installation'], $key);
    $now = new DateTimeImmutable('now', new DateTimeZone('UTC'));
    $end = $now->format('Y-m-d H:i:s.u');
    $start = $now->modify('-'.$v['elapsed'].' seconds')->format('Y-m-d H:i:s.u');
    $db->beginTransaction();
    try {
        $s = $db->prepare("INSERT INTO analytics_installations
        (id,brand,model,soc_vendor,soc,os,sdk,app,first_seen,last_seen,country)
        VALUES (?,?,?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE brand=VALUES(brand),
        model=VALUES(model),soc_vendor=VALUES(soc_vendor),soc=VALUES(soc),os=VALUES(os),
        sdk=VALUES(sdk),app=VALUES(app),last_seen=VALUES(last_seen),country=VALUES(country)");
        $s->execute([$id,$v['brand'],$v['model'],$v['soc_vendor'],$v['soc'],$v['os'],$v['sdk'],$v['app'],$end,$end,$country]);
        // Unique visit ID = one interval, not one row per heartbeat. Preserve original page/session.
        // Idempotent duplicate or late packet: elapsed never decreases, closed never reopens.
        $s = $db->prepare("INSERT INTO analytics_visits
        (installation_id,visit_id,session_id,page,country,os,started_at,ended_at,elapsed,closed,received_at)
        VALUES (?,?,?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE
        ended_at=IF(VALUES(elapsed)>elapsed AND closed=0,
            TIMESTAMPADD(SECOND,VALUES(elapsed),started_at),ended_at),
        received_at=IF(closed=0 AND VALUES(elapsed)>=elapsed,VALUES(received_at),received_at),
        elapsed=IF(closed=0,GREATEST(elapsed,VALUES(elapsed)),elapsed),closed=GREATEST(closed,VALUES(closed))");
        $s->execute([$id,$v['visit'],$v['session'],$v['page'],$country,$v['os'],$start,$end,$v['elapsed'],$v['closed'],$end]);
        $db->commit();
    } catch (Throwable $e) { $db->rollBack(); throw $e; }
}
function date_range(string $start, string $end): array {
    $zone = new DateTimeZone('Asia/Shanghai');
    $a = DateTimeImmutable::createFromFormat('!Y-m-d', $start, $zone);
    $b = DateTimeImmutable::createFromFormat('!Y-m-d', $end, $zone);
    if (!$a || !$b || $a->format('Y-m-d') !== $start || $b->format('Y-m-d') !== $end ||
        $b < $a || $a->diff($b)->days > 365) throw new InvalidArgumentException('Invalid range (maximum 366 days)');
    $b=$b->modify('+1 day');
    $prev=$a->sub($a->diff($b));
    $utc = new DateTimeZone('UTC');
    return [$a->setTimezone($utc)->format('Y-m-d H:i:s'),$b->setTimezone($utc)->format('Y-m-d H:i:s'),
        $prev->setTimezone($utc)->format('Y-m-d H:i:s')];
}
