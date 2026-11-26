<?php
declare(strict_types=1);
if (PHP_SAPI!=='cli') { http_response_code(404); exit; }
require __DIR__.'/bootstrap.php';
$db=database();
$days=max(1,min(365,(int)(settings()['retention_days'] ?? 90)));
$db->exec("DELETE FROM analytics_visits WHERE ended_at<UTC_TIMESTAMP()-INTERVAL $days DAY");
$db->exec("DELETE FROM analytics_installations WHERE last_seen<UTC_TIMESTAMP()-INTERVAL $days DAY");
echo "Retention cleanup complete.\n";
