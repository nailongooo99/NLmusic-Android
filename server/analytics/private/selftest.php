<?php
declare(strict_types=1);
if (PHP_SAPI !== 'cli') { http_response_code(404); exit; }
require __DIR__.'/bootstrap.php';
function check(bool $value,string $name): void {
    if (!$value) throw new RuntimeException("FAIL: ".$name);
    echo "PASS: ".$name.PHP_EOL;
}
$event=['installation'=>'123e4567-e89b-42d3-a456-426614174000',
'session'=>'123e4567-e89b-42d3-a456-426614174001','visit'=>'123e4567-e89b-42d3-a456-426614174002',
'page'=>'search','elapsed'=>600,'closed'=>true,'model'=>'PKT110','brand'=>'OPPO',
'soc'=>'SM8650','soc_vendor'=>'Qualcomm','os'=>'15','sdk'=>35,'app'=>'2.0'];
$r=validate_visit($event);
check($r['elapsed']===600 && $r['closed']===1 && $r['model']==='PKT110','valid 10-minute visit');
$long=$event; $long['elapsed']=90000;
check(validate_visit($long)['elapsed']===90000,'valid visit longer than 24 hours');
foreach (['elapsed'=>-1,'page'=>'<script>','sdk'=>32,'visit'=>'bad','closed'=>'true','model'=>str_repeat('x',81)] as $field=>$bad) {
    $e=$event; $e[$field]=$bad; $rejected=false;
    try { validate_visit($e); } catch (InvalidArgumentException $ex) { $rejected=true; }
    check($rejected,'reject invalid '.$field);
}
check(date_range('2026-11-08','2026-11-08')===['2026-11-07 16:00:00','2026-11-08 16:00:00','2026-11-06 16:00:00'],'Beijing day and previous-day boundary');
try { date_range('2026-02-30','2026-03-01'); throw new RuntimeException('FAIL: invalid date'); }
catch (InvalidArgumentException $e) { echo "PASS: reject invalid calendar date\n"; }
echo "Validation-only tests passed; database and Android tests require deployment.\n";
