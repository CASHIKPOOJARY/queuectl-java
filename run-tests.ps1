Write-Host "=== QueueCTL Automated Test Script ==="

# 1. Clean DB
if (Test-Path "queuectl-db.mv.db") { Remove-Item "queuectl-db.mv.db" }
if (Test-Path "queuectl-db.trace.db") { Remove-Item "queuectl-db.trace.db" }

# 2. Enqueue a job
Write-Host "`n[TEST] Enqueue job"
java -jar target/queuectl-0.1.0-jar-with-dependencies.jar enqueue "echo Hello Test"

# 3. List pending
Write-Host "`n[TEST] List pending jobs"
java -jar target/queuectl-0.1.0-jar-with-dependencies.jar list --state=pending

# 4. Start worker for 3 seconds
Write-Host "`n[TEST] Start worker for 3 seconds"
$process = Start-Process -FilePath "java" -ArgumentList "-jar target/queuectl-0.1.0-jar-with-dependencies.jar worker start" -NoNewWindow -PassThru
Start-Sleep -Seconds 3
$process.CloseMainWindow()

# 5. Check completed
Write-Host "`n[TEST] List completed jobs"
java -jar target/queuectl-0.1.0-jar-with-dependencies.jar list --state=completed

Write-Host "`n=== TEST COMPLETE ==="
