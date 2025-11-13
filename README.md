# QueueCTL – Background Job Queue System (Java)

## 🚀 Overview
QueueCTL is a lightweight, CLI-based background job queue system written in **Java**.  
It supports persistent job storage, multiple workers, exponential backoff retries, and a Dead Letter Queue (DLQ).  
This project is designed as a production-like system for background job execution.

---

## 🧩 Features

### ✅ Core Features (Required)
- Enqueue background jobs  
- Worker system with parallel processing  
- Persistent job storage (H2 embedded DB)  
- Automatic retries with exponential backoff  
- Dead Letter Queue for permanently failed jobs  
- Job states: `pending`, `processing`, `completed`, `failed`, `dead`  
- CLI-based management  
- Configurable global settings (retry count, backoff base)

### ⭐ Additional Features
- Graceful worker shutdown  
- JSON job input support  
- Pretty JSON output  
- ISO timestamps  
- Executable JAR with dependencies

---

## 🛠 Tech Stack

| Component | Technology |
|----------|------------|
| Language | Java 17 |
| CLI Parser | Picocli |
| Database | H2 Embedded |
| JSON | Jackson |
| Build Tool | Maven |

---

# 📦 Installation & Setup

## 1. Clone the Repository

```bash
git clone https://github.com/YOUR_USERNAME/queuectl-java
cd queuectl-java
```

## 2. Build the Project

```bash
mvn clean package
```

This generates:

```
target/queuectl-0.1.0-jar-with-dependencies.jar
```

## 3. Run QueueCTL

```bash
java -jar target/queuectl-0.1.0-jar-with-dependencies.jar --help
```

---

# 📚 CLI Usage

## 📝 1. Enqueue a Job

### Raw command
```bash
queuectl enqueue "echo Hello World"
```

### JSON Job
```bash
queuectl enqueue '{"id":"job1","command":"echo Hi"}'
```

## 🔧 2. Worker Commands

Start 3 workers:

```bash
queuectl worker start --count 3
```

Stop workers:

```bash
queuectl worker stop
```

## 📊 3. Status

```bash
queuectl status
```

Output:

```
Pending: 1
Processing: 0
Completed: 5
Dead: 2
```

## 📋 4. Listing Jobs

```bash
queuectl list --state=pending
```

## 💀 5. Dead Letter Queue

List dead jobs:

```bash
queuectl dlq list
```

Retry a job:

```bash
queuectl dlq retry <job-id>
```

## ⚙ 6. Configuration

### Set max retries globally:
```bash
queuectl config set max-retries 5
```

### Set exponential backoff base
```bash
queuectl config set backoff-base 2
```

Show config:

```bash
queuectl config get
```

---

# 🔄 Job Lifecycle

```
pending → processing → completed
pending → processing → failed → pending (retry)
pending → processing → failed (max retries reached) → dead
```

---

# ⏳ Retry & Backoff Logic

Formula:

```
delay = base_backoff_seconds ^ attempts
```

Example (`base=2`, attempt=3):

```
delay = 2³ = 8 seconds
```

---

# 🏗 Architecture Overview

### Components:

```
+---------------------+
|      queuectl       |
|     (CLI Tool)      |
+----------+----------+
           |
           v
+---------------------+
|     Job Store       |
|  (H2 Persistence)   |
+---------------------+
           |
           v
+---------------------+
|    Worker Pool      |
|  parallel workers   |
+---------------------+
```

### Worker Flow

```
pick pending job
 → lock job (state=processing)
 → run command
 → check exit code
     → 0 → completed
     → non-zero → failed or dead
```

---

# 🧪 Test Guide (Required)

Create file: `run-tests.ps1`

```powershell
echo "Running QueueCTL Tests"

# cleanup
Remove-Item queuectl-db.mv.db -ErrorAction Ignore

# test 1: enqueue
java -jar target/queuectl-0.1.0-jar-with-dependencies.jar enqueue "echo Test"

# test 2: list pending
java -jar target/queuectl-0.1.0-jar-with-dependencies.jar list --state=pending

# test 3: worker test
Start-Job -ScriptBlock {
    java -jar target/queuectl-0.1.0-jar-with-dependencies.jar worker start --count 1
}

Start-Sleep -Seconds 2
java -jar target/queuectl-0.1.0-jar-with-dependencies.jar status
```

---

# 📼 Demo Video (Required)

Record yourself running:

- enqueue job  
- start workers  
- job processed  
- job failure retry  
- DLQ job retry  
- status / list  

Upload to Google Drive and place the link here.

---

# 📁 Folder Structure

```
queuectl-java/
│── src/main/java/com/example/queuectl/
│── pom.xml
│── README.md
│── target/
│── run-tests.ps1
```

---

# 📝 Assumptions & Trade-offs

- H2 chosen for simplicity; SQLite would also work.  
- Workers run as threads inside one process (not separate processes).  
- Commands are executed using OS shell.  
- No job timeouts included unless required.  

---

# ✔ Submission Checklist

- [x] Working CLI  
- [x] Persistent storage  
- [x] Worker system  
- [x] Retry mechanism  
- [x] Exponential backoff  
- [x] DLQ  
- [x] Config management  
- [x] README.md  
- [x] Test script  

---

# 🎉 Final Notes

You now have a fully working QueueCTL system suitable for internship submission.

For improvements:
- Add job priorities  
- Add job timeout  
- Add logs and metrics  
- Add Web dashboard (Spring Boot or React)

Good luck on your internship!
