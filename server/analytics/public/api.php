<?php
declare(strict_types=1);
require_once dirname(__DIR__) . '/private/bootstrap.php';
header('Content-Type: application/json; charset=utf-8');
header('Cache-Control: no-store');
header('X-Content-Type-Options: nosniff');
function reply(array $data, int $status=200): never {
    http_response_code($status);
    echo json_encode($data, JSON_UNESCAPED_UNICODE | JSON_INVALID_UTF8_SUBSTITUTE | JSON_THROW_ON_ERROR);
    exit;
}
function body(): array {
    if ((int)($_SERVER['CONTENT_LENGTH'] ?? 0) > 4096) reply(['error'=>'Payload too large'],413);
    if (!str_starts_with(strtolower($_SERVER['CONTENT_TYPE'] ?? ''),'application/json'))
        reply(['error'=>'JSON required'],415);
    $raw = file_get_contents('php://input',false,null,0,4097);
    if (strlen($raw)>4096) reply(['error'=>'Payload too large'],413);
    $data=json_decode($raw,true,16,JSON_THROW_ON_ERROR);
    if (!is_array($data)) throw new InvalidArgumentException('Invalid JSON');
    return $data;
}
function admin_session(): void {
    ini_set('session.use_strict_mode','1');
    session_name('nailong_admin');
    session_set_cookie_params(['lifetime'=>0,'path'=>'/','secure'=>true,'httponly'=>true,'samesite'=>'Strict']);
    session_start();
}
function csrf(array $data): void {
    if (!is_string($data['csrf'] ?? null) || !hash_equals($_SESSION['csrf'] ?? '',$data['csrf']))
        reply(['error'=>'Invalid CSRF token'],403);
}
function require_admin(): void {
    if (empty($_SESSION['admin']) || time()-($_SESSION['last'] ?? 0)>1800)
        reply(['error'=>'Login required'],401);
    $_SESSION['last']=time();
}
function overview(PDO $db, array $r): array {
    [$a,$b,$previous]=$r;
    $where='started_at>=? AND started_at<?';
    $agg="COUNT(*) pv,COUNT(DISTINCT installation_id) uv,COUNT(DISTINCT CONCAT(installation_id,':',session_id)) sessions,COALESCE(SUM(elapsed),0) seconds";
    $curr=query($db,"SELECT $agg FROM analytics_visits WHERE $where",[$a,$b])[0];
    $prev=query($db,"SELECT $agg FROM analytics_visits WHERE $where",[$previous,$a])[0];
    $active=query($db,"SELECT $agg FROM analytics_visits WHERE closed=0 AND received_at>=UTC_TIMESTAMP()-INTERVAL 90 SECOND")[0];
    $activePages=query($db,"SELECT page,COUNT(DISTINCT installation_id) uv,COUNT(*) pv FROM analytics_visits WHERE closed=0 AND received_at>=UTC_TIMESTAMP()-INTERVAL 90 SECOND GROUP BY page ORDER BY uv DESC LIMIT 30");
    $trend=query($db,"SELECT DATE(DATE_ADD(started_at,INTERVAL 8 HOUR)) day,$agg FROM analytics_visits WHERE $where GROUP BY day ORDER BY day",[$a,$b]);
    $prevTrend=query($db,"SELECT DATE(DATE_ADD(started_at,INTERVAL 8 HOUR)) day,$agg FROM analytics_visits WHERE $where GROUP BY day ORDER BY day",[$previous,$a]);
    $breakdown=[];
    foreach (['page','country','os'] as $col) {
        $breakdown[$col]=query($db,"SELECT $col label,$agg FROM analytics_visits WHERE $where GROUP BY $col ORDER BY pv DESC LIMIT 100",[$a,$b]);
    }
    $activity=[];
    $now=new DateTimeImmutable('now',new DateTimeZone('Asia/Shanghai'));
    $today=$now->setTime(0,0);
    foreach (['day'=>$today,'week'=>$today->modify('monday this week'),'month'=>$today->modify('first day of this month'),'year'=>$today->setDate((int)$today->format('Y'),1,1)] as $k=>$since) {
        $start=$since->setTimezone(new DateTimeZone('UTC'))->format('Y-m-d H:i:s');
        $activity[$k]=query($db,"SELECT COUNT(DISTINCT installation_id) uv FROM analytics_visits WHERE started_at>=? AND started_at<=UTC_TIMESTAMP()",[$start])[0]['uv'];
    }
    return ['current'=>$curr,'previous'=>$prev,'active'=>$active,'active_pages'=>$activePages,
        'trend'=>$trend,'previous_trend'=>$prevTrend,'breakdown'=>$breakdown,'activity'=>$activity];
}
try {
    $method=$_SERVER['REQUEST_METHOD'] ?? 'GET';
    $action=$_GET['action'] ?? 'ingest';
    if ($action==='ingest' && $method==='POST') {
        $v=validate_visit(body());
        ingest(database(),$v,country_code(),settings()['hmac_key']);
        reply(['ok'=>true]);
    }
    admin_session();
    if ($action==='session' && $method==='GET') {
        $_SESSION['csrf'] ??= bin2hex(random_bytes(32));
        reply(['csrf'=>$_SESSION['csrf'],'logged_in'=>!empty($_SESSION['admin']) && time()-($_SESSION['last'] ?? 0)<=1800]);
    }
    if ($action==='login' && $method==='POST') {
        $data=body(); csrf($data); $config=settings();
        if (time()<($_SESSION['retry_after'] ?? 0)) reply(['error'=>'Try later'],429);
        $user=$data['user'] ?? ''; $password=$data['password'] ?? '';
        if (!is_string($user) || !is_string($password) || strlen($password)>256 ||
            !hash_equals($config['admin_user'],$user) || !password_verify($password,$config['admin_hash'])) {
            $_SESSION['retry_after']=time()+3;
            reply(['error'=>'Invalid credentials'],401);
        }
        session_regenerate_id(true); $_SESSION=['admin'=>true,'last'=>time(),'csrf'=>bin2hex(random_bytes(32))];
        reply(['ok'=>true,'csrf'=>$_SESSION['csrf']]);
    }
    require_admin();
    if ($action==='logout' && $method==='POST') { csrf(body()); $_SESSION=[]; session_destroy(); reply(['ok'=>true]); }
    if ($method!=='GET') reply(['error'=>'Method not allowed'],405);
    session_write_close();
    $db=database();
    $today=(new DateTimeImmutable('now',new DateTimeZone('Asia/Shanghai')))->format('Y-m-d');
    if ($action==='overview') reply(overview($db,date_range($_GET['start'] ?? $today,$_GET['end'] ?? $today)));
    $offset=max(0,min(1000000,(int)($_GET['offset'] ?? 0)));
    if ($action==='users') {
        reply(['rows'=>query($db,"SELECT i.*,m.market_name model_market,s.market_name soc_market
            FROM analytics_installations i
            LEFT JOIN analytics_names m ON m.kind='model' AND m.code=i.model
            LEFT JOIN analytics_names s ON s.kind='soc' AND s.code=i.soc
            ORDER BY i.last_seen DESC,i.id LIMIT 50 OFFSET $offset")]);
    }
    if ($action==='history') {
        $id=$_GET['id'] ?? '';
        if (!is_string($id)||!preg_match('/^[0-9a-f]{64}$/D',$id)) throw new InvalidArgumentException('Invalid user');
        $user=query($db,"SELECT i.*,m.market_name model_market,s.market_name soc_market
            FROM analytics_installations i
            LEFT JOIN analytics_names m ON m.kind='model' AND m.code=i.model
            LEFT JOIN analytics_names s ON s.kind='soc' AND s.code=i.soc WHERE i.id=?",[$id]);
        if (!$user) reply(['error'=>'Not found'],404);
        reply(['user'=>$user[0],'rows'=>query($db,"SELECT page,session_id,started_at,ended_at,elapsed,closed,country,os
            FROM analytics_visits WHERE installation_id=? ORDER BY started_at DESC,visit_id LIMIT 50 OFFSET $offset",[$id])]);
    }
    if ($action==='live') reply(['rows'=>query($db,"SELECT v.installation_id,v.session_id,v.page,v.started_at,v.ended_at,v.elapsed,i.model,i.os
        FROM analytics_visits v JOIN analytics_installations i ON i.id=v.installation_id
        WHERE v.closed=0 AND v.received_at>=UTC_TIMESTAMP()-INTERVAL 90 SECOND
        ORDER BY v.received_at DESC LIMIT 100")]);
    reply(['error'=>'Not found'],404);
} catch (InvalidArgumentException|JsonException|TypeError $e) {
    reply(['error'=>'Invalid request'],400);
} catch (Throwable $e) {
    error_log('Nailong analytics: '.get_class($e)); // Do not leak credentials, SQL, IP or payload.
    reply(['error'=>'Service unavailable'],503);
}
