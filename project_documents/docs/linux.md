# Linux Interview Notes for AWS DevOps Engineer

## 1. What is a Process in Linux?

A **process** is a running instance of a program.

Simple difference:

```text
Program = file stored on disk
Process = running program in memory
```

Example:

```bash
java -jar app.jar
```

Here:

```text
app.jar = application file on disk
java process = running instance in memory
```

A process has:

```text
PID              = Process ID
PPID             = Parent Process ID
User             = user running the process
State            = running/sleeping/zombie/etc.
CPU usage
Memory usage
Open files
Environment variables
Working directory
Command
```

Check processes:

```bash
ps aux
ps -ef
```

Check one process:

```bash
ps -o pid,ppid,user,stat,%cpu,%mem,cmd -p <PID>
```

Example:

```bash
ps -o pid,ppid,user,stat,%cpu,%mem,cmd -p 1234
```

---

## 2. Process vs Logs

A process itself does not automatically have logs.

The **application running inside the process** writes logs.

Examples:

```text
nginx process   → nginx logs
java process    → application logs
jenkins process → Jenkins logs
kubelet process → kubelet logs
```

Common logs:

```bash
journalctl -u myapp -n 100
tail -n 100 /var/log/myapp/app.log
```

Meaning:

```text
journalctl = systemd/service logs
tail       = file-based application logs
```

---

## 3. Basic Process Management Commands

### List running processes

```bash
ps aux
ps -ef
```

Example:

```bash
ps aux | grep java
ps -ef | grep nginx
```

### Find process by name

```bash
pgrep java
pgrep -a java
pidof nginx
```

### Process tree

```bash
pstree -p
```

Example:

```text
systemd(1)
 └─sshd(900)
    └─bash(1200)
       └─sleep(1300)
```

### Check process state

```bash
ps -o pid,ppid,user,stat,cmd -p <PID>
```

Process states:

```text
R = Running
S = Interruptible sleep
D = Uninterruptible sleep
T = Stopped
Z = Zombie
```

---

## 4. Foreground and Background Process

### Foreground process

A foreground process runs directly in the terminal and blocks it.

Example:

```bash
sleep 100
```

Terminal is blocked until command completes.

Stop it:

```text
Ctrl + C
```

Pause it:

```text
Ctrl + Z
```

---

### Background process

Run process in background:

```bash
sleep 100 &
```

Check background jobs:

```bash
jobs
```

Bring background job to foreground:

```bash
fg %1
```

Continue stopped job in background:

```bash
bg %1
```

---

## 5. nohup, disown, tmux, systemd

### Run command after logout

```bash
nohup ./backup.sh > backup.log 2>&1 &
```

Meaning:

```text
nohup     = keep running after logout
> log     = send output to log file
2>&1      = send errors to same log file
&         = run in background
```

### Detach existing background job

```bash
long-command &
jobs
disown %1
```

### tmux

Used for long-running manual work.

```bash
tmux
./long-script.sh
```

Detach:

```text
Ctrl + B then D
```

Reattach:

```bash
tmux attach
```

---

## 6. systemd

`systemd` is the main service manager in modern Linux.

It usually runs as PID 1.

Check:

```bash
ps -p 1 -f
```

`systemd` manages services like:

```text
nginx
docker
jenkins
kubelet
ssh
mysql
postgres
custom applications
```

### systemctl

`systemctl` is used to control systemd services.

```bash
sudo systemctl status nginx
sudo systemctl start nginx
sudo systemctl stop nginx
sudo systemctl restart nginx
sudo systemctl enable nginx
sudo systemctl disable nginx
```

### journalctl

`journalctl` is used to check systemd logs.

```bash
journalctl -u nginx -n 100
journalctl -u nginx -f
```

### Interview answer

```text
systemd is the init system and service manager in Linux. It runs as PID 1 and manages services like nginx, docker, Jenkins, kubelet, and sshd. We use systemctl to start, stop, restart, enable, disable, and check service status. We use journalctl to check service logs.
```

---

## 7. Zombie Process and Orphan Process

### Zombie Process

A zombie process is a process that has finished execution, but its parent has not collected its exit status.

It appears as:

```text
Z
<defunct>
```

Check zombie processes:

```bash
ps aux | grep Z
ps -eo pid,ppid,stat,cmd | awk '$3 ~ /Z/ {print}'
```

Example:

```text
PID    PPID   STAT   CMD
1234   1000   Z      [app] <defunct>
```

Important:

```text
Zombie process is already dead.
It does not consume CPU.
It occupies one process table entry.
Usually we cannot kill it directly.
We need to check/restart its parent process.
```

Check parent:

```bash
ps -p <PPID> -f
```

---

### Orphan Process

An orphan process is a child process whose parent has exited, but the child is still running.

Then Linux adopts it under PID 1/systemd.

Simple:

```text
Zombie = child dead, parent alive but did not collect
Orphan = parent dead, child still alive
```

Check PPID:

```bash
ps -o pid,ppid,stat,cmd -p <PID>
```

If PPID is `1`, it may be adopted by systemd.

---

## 8. Sleep States in Linux

### Interruptible Sleep - S

Process is waiting for something and can be interrupted.

Example:

```bash
sleep 100
```

Can be killed:

```bash
kill <PID>
```

State:

```text
S
```

---

### Uninterruptible Sleep - D

Process is waiting for low-level I/O like disk, NFS, EBS, or storage.

Even `kill -9` may not work immediately.

Check D-state processes:

```bash
ps -eo pid,ppid,stat,cmd | awk '$3 ~ /D/ {print}'
```

Common causes:

```text
Disk issue
NFS hang
EBS/storage issue
Filesystem problem
Kernel waiting on I/O
```

Debug:

```bash
df -h
mount
dmesg | tail -50
```

---

## 9. Kill Commands and Signals

Graceful terminate:

```bash
kill <PID>
```

Force kill:

```bash
kill -9 <PID>
```

Kill by process name:

```bash
pkill java
killall nginx
```

List signals:

```bash
kill -l
```

Common signals:

```text
SIGTERM = 15 = graceful terminate
SIGKILL = 9  = force kill
SIGINT  = 2  = Ctrl+C
SIGHUP  = 1  = hangup/reload
SIGSTOP = stop process
SIGCONT = continue process
```

Interview line:

```text
I first use kill for graceful termination. I use kill -9 only as a last option. If kill -9 does not work, I check whether the process is in D state or zombie state.
```

---

## 10. CPU Debugging

### Check live CPU

```bash
top
```

### Check CPU cores

```bash
nproc
```

### Check load average

```bash
uptime
```

Compare load average with CPU cores.

Example:

```text
2 CPU cores
Load average = 8
```

This means server is overloaded.

### Find top CPU processes

```bash
ps aux --sort=-%cpu | head
```

Meaning:

```text
ps aux              = show all processes
--sort=-%cpu        = sort by highest CPU usage
head                = show top 10 lines
```

Check process details:

```bash
ps -o pid,ppid,user,stat,%cpu,%mem,cmd -p <PID>
```

### CPU 100% troubleshooting answer

```text
If server CPU is 100%, I first check live usage using top and compare load average with CPU cores using nproc. Then I identify the top CPU-consuming process using ps aux --sort=-%cpu | head. After finding the PID, I check process details, logs, recent deployments, cron jobs, traffic spike, and dependency issues. Based on root cause, I may stop an unwanted job, restart the service, scale the application, or rollback a bad deployment. I avoid directly killing processes without understanding impact.
```

---

## 11. Memory/RAM Debugging

Memory means RAM.

Examples:

```text
2 GB RAM
4 GB RAM
8 GB RAM
16 GB RAM
```

Applications are stored on disk, but when they run, Linux loads them into RAM.

Simple flow:

```text
Program on disk
   ↓
Loaded into RAM
   ↓
CPU executes it
   ↓
Running process
```

Check memory:

```bash
free -h
```

Important columns:

```text
total       = total RAM
used        = used RAM
free        = unused RAM
buff/cache  = Linux cache/buffer
available   = memory available for new apps
swap        = disk used as emergency memory
```

Most important:

```text
available memory
swap usage
```

Find top memory processes:

```bash
ps aux --sort=-%mem | head
```

Check OOM kills:

```bash
dmesg | grep -i "killed process"
journalctl -k | grep -i oom
```

Interview line:

```text
free -h shows RAM usage in human-readable format. I mainly check available memory and swap usage. If available memory is very low or swap is high, the server may be under memory pressure. Then I find memory-heavy processes using ps aux --sort=-%mem | head.
```

---

## 12. Port Debugging

Check listening ports:

```bash
ss -tulnp
```

Check specific port:

```bash
sudo ss -tulnp | grep ':8080'
```

Meaning of options:

```text
-t = TCP
-u = UDP
-l = listening ports
-n = numeric port/IP
-p = process name/PID
```

Alternative:

```bash
sudo lsof -i :8080
```

Example output:

```text
tcp LISTEN 0 50 *:8080 *:* users:(("java",pid=1234))
```

Meaning:

```text
Port 8080 is listening.
Java process with PID 1234 is using it.
*:8080 means listening on all interfaces.
```

If output shows:

```text
127.0.0.1:8080
```

It means the app is listening only on localhost. External users cannot access it.

For external access, app usually needs:

```text
0.0.0.0:8080
*:8080
```

---

## 13. Application Running but Not Accessible

Troubleshooting flow:

```bash
ps aux | grep myapp
systemctl status myapp
sudo ss -tulnp | grep ':8080'
curl -v localhost:8080
journalctl -u myapp -n 100
tail -n 100 /var/log/myapp/app.log
top
free -h
df -h
```

Interpretation:

```text
Process running does not mean application healthy.

If port is not listening:
  app may not have started correctly
  wrong port configured
  app failed before binding port

If local curl fails:
  app issue, logs/config/dependency/resource issue

If local curl works but external access fails:
  firewall, security group, load balancer, DNS, routing issue
```

Interview answer:

```text
If the application is down but the process is running, I first verify whether the app is listening on the expected port using ss or lsof. Then I test locally using curl localhost:<port>. If local curl fails, I check app logs, systemd logs, config, CPU, memory, disk, and dependencies. If local curl works but users cannot access externally, I check firewall, security group, load balancer, DNS, reverse proxy, or routing.
```

---

## 14. Port 8080 Inaccessible

Troubleshooting:

```bash
ps aux | grep myapp
sudo ss -tulnp | grep ':8080'
sudo lsof -i :8080
curl -v localhost:8080
journalctl -u myapp -n 100
sudo ufw status
nc -vz <server-ip> 8080
```

Possible causes:

```text
Application not running
Application running on different port
Port listening only on 127.0.0.1
Linux firewall blocking
AWS Security Group blocking
NACL blocking
Load balancer health check failing
DNS issue
Application error
```

Interview answer:

```text
If port 8080 is inaccessible, I first check whether the process is running. Then I verify if port 8080 is listening using sudo ss -tulnp | grep ':8080'. If it is not listening, I check application logs and service status. If it is listening, I test locally using curl localhost:8080. If local works but remote fails, I check firewall, security group, NACL, route table, load balancer, and DNS.
```

---

## 15. Logs in Linux

### systemd logs

```bash
journalctl -u myapp -n 100
journalctl -u myapp -f
journalctl -u myapp -n 100 -f
```

Meaning:

```text
-u myapp = logs for myapp service
-n 100   = last 100 lines
-f       = follow live logs
```

### File logs

```bash
tail -n 100 /var/log/myapp/app.log
tail -f /var/log/myapp/app.log
tail -n 100 -f /var/log/myapp/app.log
```

### Difference

```text
journalctl -u myapp -n 100
= reads last 100 logs from systemd journal for myapp service

tail -n 100 /var/log/myapp/app.log
= reads last 100 lines from application log file
```

Use both:

```text
journalctl → service startup/failure/stdout/stderr
tail       → application-specific errors
```

---

## 16. Log Analysis Commands

Search errors:

```bash
grep -i "error" /var/log/myapp/app.log
```

Search multiple keywords:

```bash
grep -Ei "error|failed|exception|timeout|denied|refused|critical" /var/log/myapp/app.log
```

Search systemd logs:

```bash
journalctl -u myapp | grep -Ei "error|failed|exception|timeout|denied"
```

Logs by time:

```bash
journalctl -u myapp --since "2026-06-28 10:00" --until "2026-06-28 11:00"
```

Read large file:

```bash
less /var/log/myapp/app.log
```

Inside less:

```text
/error    search error
n         next match
Shift+G   go to end
q         quit
```

Compressed logs:

```bash
zgrep -i "error" /var/log/myapp/app.log.2.gz
```

Kernel logs:

```bash
dmesg | tail -50
journalctl -k -n 100
```

Interview answer:

```text
To analyze logs, I first identify whether logs are systemd logs or file-based application logs. For systemd services, I use journalctl -u service-name -n 100. For file logs, I use tail and less. Then I search for errors using grep with keywords like error, failed, exception, timeout, denied, and refused. If the issue happened at a specific time, I filter logs by time. After finding the error, I correlate it with CPU, memory, disk, port, service status, and dependency checks.
```

---

# Filesystem and Storage

## 17. Linux Filesystem Structure

Linux starts from root directory:

```text
/
```

Important directories:

```text
/etc       = configuration files
/var/log   = logs
/home      = normal user home directories
/root      = root user home
/opt       = third-party/custom apps
/tmp       = temporary files
/usr/bin   = binaries/commands
/dev       = device files
/boot      = boot files
```

Important difference:

```text
/      = root directory of entire system
/root  = home directory of root user
```

---

## 18. /dev Directory

`/dev` contains device files.

Linux represents devices as files.

Examples:

```text
/dev/xvda
/dev/nvme0n1
/dev/sda
/dev/null
/dev/tty
```

Disk examples:

```bash
lsblk
```

Example:

```text
NAME    SIZE MOUNTPOINT
xvda     30G /
xvdf    100G /data
```

Meaning:

```text
/dev/xvda = root disk
/dev/xvdf = extra disk mounted on /data
```

`/dev/null` is a black hole.

```bash
command > /dev/null 2>&1
```

Meaning:

```text
discard normal output and error output
```

Interview line:

```text
/dev is a special directory that contains device files. Linux represents disks, terminals, null device, and other hardware/virtual devices as files under /dev. As a DevOps engineer, I mostly check /dev while debugging disks and mounts using lsblk, df -h, and mount.
```

---

## 19. df vs du

### df

`df` shows filesystem/mount usage.

```bash
df -h
```

Example:

```text
Filesystem      Size  Used Avail Use% Mounted on
/dev/xvda1       30G   25G  5G    84% /
/dev/xvdf       100G   60G  40G   60% /data
```

Use:

```text
Check which filesystem is full
```

### du

`du` shows directory/file usage.

```bash
du -sh /var/log
du -sh /var/* 2>/dev/null
```

Use:

```text
Find which directory/file is consuming space
```

Interview line:

```text
df shows disk usage at filesystem or mount point level, while du shows disk usage at directory or file level. In debugging, I first use df -h to identify which filesystem is full, then use du -sh to find which directory or file is consuming space.
```

---

## 20. Disk Full Debugging

Symptoms:

```text
No space left on device
Cannot write logs
Docker pull failed
Jenkins build failed
Database write failed
```

Check disk:

```bash
df -h
```

Find large directories:

```bash
du -sh /* 2>/dev/null
du -sh /var/* 2>/dev/null
du -sh /var/log/* 2>/dev/null
```

Find large files:

```bash
find / -type f -size +500M 2>/dev/null
find /var/log -type f -size +100M
```

Check deleted files still held by process:

```bash
sudo lsof | grep deleted
```

If large deleted log is still held:

```bash
sudo systemctl restart myapp
```

Better than deleting active log:

```bash
sudo truncate -s 0 /var/log/myapp/app.log
```

Interview line:

```text
If disk is full, I check df -h to identify the full filesystem. Then I use du -sh and find to locate large directories and files. If space is not released after deleting logs, I check lsof | grep deleted because a process may still hold the deleted file inode.
```

---

## 21. Inode and Inode Usage

An inode is the real identity/metadata structure of a file.

It stores:

```text
permissions
owner
group
file size
timestamps
data block location
link count
```

It does not store file name.

Check inode:

```bash
ls -li
```

Example:

```text
12345 -rw-r--r-- 1 ubuntu ubuntu 6 file.txt
```

Here:

```text
12345 = inode number
```

### Inode usage

Every file, directory, or symlink uses one inode.

Check inode usage:

```bash
df -i
```

Example:

```text
Filesystem    Inodes   IUsed   IFree  IUse%
/dev/xvda1    100000   99000   1000   99%
```

If `df -h` shows free space but app says:

```text
No space left on device
```

Then check:

```bash
df -i
```

If inode is full, it means too many small files exist.

Find many files:

```bash
find /tmp -type f | wc -l
find /var/log -type f | wc -l
find /var -xdev -type f | wc -l
```

Interview line:

```text
df -h checks storage space. df -i checks inode availability. If disk has free space but system says no space left on device, inode usage may be full due to too many small files.
```

---

## 22. find Command

Basic syntax:

```bash
find <path> <condition> <action>
```

Find by name:

```bash
find /home -name "app.log"
find /home -iname "app.log"
```

Find only files:

```bash
find /var/log -type f
```

Find directories:

```bash
find /opt -type d
```

Find log files:

```bash
find /var/log -type f -name "*.log"
```

Find large files:

```bash
find / -type f -size +500M 2>/dev/null
find /var/log -type f -size +100M
```

Find files modified in last 1 day:

```bash
find /var/log -type f -mtime -1
```

Find files older than 7 days:

```bash
find /var/log -type f -mtime +7
```

Find files modified in last 30 minutes:

```bash
find /var/log -type f -mmin -30
```

Find files by owner:

```bash
find /opt/myapp -user appuser
```

Find files not owned by user:

```bash
find /opt/myapp ! -user appuser
```

Find empty files:

```bash
find /tmp -type f -empty
```

Find and delete old logs carefully:

```bash
find /var/log/myapp -type f -name "*.log" -mtime +7
find /var/log/myapp -type f -name "*.log" -mtime +7 -delete
```

Interview line:

```text
find is used to search files and directories based on name, type, size, owner, permissions, and modified time. In DevOps, I use it to find large files, old logs, missing config files, and files with wrong ownership.
```

---

## 23. Mount Issues

Check disks:

```bash
lsblk
```

Check mounted filesystems:

```bash
df -h
mount
findmnt
```

Important:

```text
lsblk shows attached disks.
df -h shows mounted filesystems.
```

Example:

```text
lsblk shows /dev/xvdf
df -h does not show /data
```

Meaning:

```text
Disk is attached but not mounted.
```

Interview line:

```text
For mount issues, I compare lsblk and df -h. If disk is visible in lsblk but not in df -h, the disk exists but is not mounted.
```

---

## 24. Read-only Filesystem

Symptom:

```text
Read-only file system
```

Check:

```bash
mount | grep " ro,"
findmnt
dmesg | tail -50
```

Possible reason:

```text
Filesystem errors
Disk errors
Linux remounted filesystem as read-only
```

Interview line:

```text
If permissions are correct but write fails with read-only filesystem, I check mount status using mount/findmnt and kernel logs using dmesg.
```

---

# Users, Groups, Permissions

## 25. Users and Groups

Check current user:

```bash
whoami
id
```

Check logged-in users:

```bash
who
w
```

Important files:

```text
/etc/passwd = user account info
/etc/shadow = encrypted password info
/etc/group  = group info
```

Check user:

```bash
id ubuntu
getent passwd ubuntu
grep ubuntu /etc/passwd
```

Check group:

```bash
groups ubuntu
getent group docker
grep docker /etc/group
```

UID and GID:

```text
UID = User ID
GID = Group ID
UID 0 = root
```

---

## 26. useradd vs adduser

### useradd

Low-level command.

```bash
sudo useradd -m -s /bin/bash sanket
sudo passwd sanket
```

Useful for scripting/automation.

### adduser

Higher-level friendly command, common on Ubuntu/Debian.

```bash
sudo adduser sanket
```

It interactively creates user, password, home directory, etc.

Interview line:

```text
useradd is a low-level command where we provide options manually. adduser is a higher-level interactive wrapper, mainly on Ubuntu/Debian. For automation, useradd is commonly used because it is predictable and non-interactive.
```

---

## 27. User Management Commands

Create user:

```bash
sudo adduser sanket
sudo useradd -m -s /bin/bash sanket
sudo passwd sanket
```

Delete user:

```bash
sudo userdel sanket
sudo userdel -r sanket
```

Create group:

```bash
sudo groupadd devops
```

Add user to group:

```bash
sudo usermod -aG devops sanket
```

Important:

```text
-aG = append to group
Do not use only -G unless you want to replace existing groups.
```

Remove user from group:

```bash
sudo gpasswd -d sanket devops
```

Lock/unlock user:

```bash
sudo usermod -L sanket
sudo usermod -U sanket
```

Change shell:

```bash
sudo usermod -s /bin/bash sanket
sudo usermod -s /usr/sbin/nologin appuser
```

Service users:

```text
jenkins
nginx
docker
mysql
postgres
appuser
```

Applications should not run as root.

---

## 28. sudo

`sudo` allows a normal user to run commands with root/admin privileges.

Examples:

```bash
sudo systemctl restart nginx
sudo apt install nginx
sudo chown appuser:appuser /opt/myapp
sudo useradd -m appuser
```

Check sudo access:

```bash
sudo -l
```

Admin groups:

```text
Ubuntu/Debian         = sudo group
RHEL/CentOS/Amazon   = wheel group
```

Add sudo access:

```bash
sudo usermod -aG sudo sanket
sudo usermod -aG wheel sanket
```

Sudoers file:

```text
/etc/sudoers
/etc/sudoers.d/
```

Edit safely:

```bash
sudo visudo
```

Interview line:

```text
sudo allows a normal Linux user to run commands with root privileges. It is safer than direct root login because sudo access can be logged and restricted. Sudo permissions are controlled by sudoers file and groups like sudo or wheel.
```

---

## 29. Linux File Permission Numbers

Permission values:

```text
read    = r = 4
write   = w = 2
execute = x = 1
```

Combinations:

```text
7 = rwx = 4+2+1
6 = rw- = 4+2
5 = r-x = 4+1
4 = r--
0 = ---
```

Positions:

```text
owner | group | others
  7   |   5   |   5
```

Example:

```bash
chmod 755 script.sh
```

Meaning:

```text
Owner  = read + write + execute
Group  = read + execute
Others = read + execute
```

Common permissions:

```text
644 = normal files/config files
755 = scripts/directories
600 = private files/secrets
400 = SSH private keys
700 = private directory
777 = full access, avoid in production
```

Example:

```bash
chmod 600 mykey.pem
chmod 755 deploy.sh
chmod 644 app.conf
```

---

## 30. chmod vs chown

### chmod

Changes permissions.

```bash
chmod 755 deploy.sh
chmod 644 app.conf
chmod 600 private.key
```

### chown

Changes owner/group.

```bash
sudo chown appuser:appuser /opt/myapp
sudo chown -R appuser:appuser /opt/myapp
```

Difference:

```text
chmod = what permissions are allowed
chown = who owns the file/directory
```

Interview line:

```text
If the wrong user owns the file, I use chown. If the correct user owns the file but does not have required read/write/execute permission, I use chmod.
```

---

## 31. Permission Denied Debugging

Symptom:

```text
Permission denied
Cannot write log file
Cannot read config
Access denied
```

Check file:

```bash
ls -l /path/to/file
```

Check directory:

```bash
ls -ld /path/to/directory
```

Check process user:

```bash
ps -o pid,user,group,cmd -p <PID>
```

Check service user:

```bash
systemctl cat myapp
```

Look for:

```text
User=appuser
WorkingDirectory=/opt/myapp
EnvironmentFile=/etc/myapp/myapp.env
```

Fix ownership:

```bash
sudo chown appuser:appuser /var/log/myapp
sudo chown -R appuser:appuser /opt/myapp
```

Fix permissions:

```bash
sudo chmod 755 /opt/myapp
sudo chmod 644 /etc/myapp/config.yml
```

Interview line:

```text
For permission denied, I check file and directory permissions using ls -l and ls -ld. Then I check which user the process is running as. If the process user does not have access, I fix ownership using chown or permission using chmod.
```

---

# Links and Inodes

## 32. Soft Link vs Hard Link

### Hard link

A hard link is another filename pointing to the same inode.

Create:

```bash
echo "hello" > file1.txt
ln file1.txt hardfile.txt
ls -li
```

Output:

```text
12345 -rw-r--r-- 2 ubuntu ubuntu file1.txt
12345 -rw-r--r-- 2 ubuntu ubuntu hardfile.txt
```

Both have same inode.

If original is deleted:

```bash
rm file1.txt
cat hardfile.txt
```

It still works.

Reason:

```text
Data exists until all hard links are removed.
```

---

### Soft link

Soft link is like a shortcut pointing to a path.

Create:

```bash
echo "hello" > file1.txt
ln -s file1.txt softfile.txt
ls -li
```

Output:

```text
12345 -rw-r--r-- file1.txt
67890 lrwxrwxrwx softfile.txt -> file1.txt
```

Soft link has different inode.

If original is deleted:

```bash
rm file1.txt
cat softfile.txt
```

It fails.

Reason:

```text
Soft link points to path. If path is gone, link breaks.
```

---

### Difference

```text
Hard link points to same inode.
Soft link points to file path.

Hard link survives original deletion.
Soft link breaks after original deletion.

Hard link cannot cross filesystem.
Soft link can cross filesystem.

Hard link usually not allowed for directories.
Soft link can point to directories.
```

---

## 33. Actual Use of Soft Link, Hard Link, Inode

### Soft link use cases

Deployment version switching:

```text
/opt/myapp/releases/v1
/opt/myapp/releases/v2
/opt/myapp/current -> /opt/myapp/releases/v2
```

Rollback:

```bash
rm /opt/myapp/current
ln -s /opt/myapp/releases/v1 /opt/myapp/current
```

Config mapping:

```bash
ln -s /etc/myapp/prod-config.yml /opt/myapp/config.yml
```

Binary shortcut:

```bash
sudo ln -s /opt/kubectl/kubectl /usr/local/bin/kubectl
```

Log directory redirection:

```bash
ln -s /data/logs/myapp /var/log/myapp
```

### Hard link use cases

```text
Backup tools
Deduplication
Multiple filenames for same file data
Avoid duplicate disk usage
```

### Inode debugging use case

Disk not released after deleting log:

```bash
sudo lsof | grep deleted
```

Reason:

```text
Filename deleted, but process still holds inode open.
```

Fix:

```bash
sudo systemctl restart myapp
```

or truncate active log:

```bash
sudo truncate -s 0 /var/log/myapp/app.log
```

Interview answer:

```text
An inode is the real metadata identity of a file. A hard link is another filename pointing to the same inode, while a soft link is a shortcut pointing to a path. Soft links are commonly used in deployments, config mapping, binary shortcuts, and log path redirection. Inodes are very useful in debugging disk issues, especially when deleted files are still held open by running processes.
```

---

# Important Debugging Scenarios

## 34. Server CPU is 100%

Commands:

```bash
top
uptime
nproc
ps aux --sort=-%cpu | head
ps -o pid,ppid,user,stat,%cpu,%mem,cmd -p <PID>
journalctl -u myapp -n 100
```

Check:

```text
Which process is consuming CPU?
Is it app, DB, cron, backup, container?
Was there recent deployment?
Traffic spike?
Infinite loop?
Dependency retry?
Bad query?
```

Actions:

```text
Stop unwanted job
Restart unhealthy service
Scale application
Increase instance size
Rollback bad deployment
Fix app/config issue
```

---

## 35. Application Down but Process Running

Commands:

```bash
ps aux | grep myapp
systemctl status myapp
sudo ss -tulnp | grep ':8080'
curl -v localhost:8080
journalctl -u myapp -n 100
tail -n 100 /var/log/myapp/app.log
top
free -h
df -h
```

Decision:

```text
Port not listening      → app startup/config issue
Local curl fails        → app/log/dependency/resource issue
Local curl works        → firewall/LB/DNS/security group issue
```

---

## 36. Port 8080 Already in Use

Check:

```bash
sudo ss -tulnp | grep ':8080'
sudo lsof -i :8080
ps -p <PID> -f
```

If old unwanted process:

```bash
kill <PID>
kill -9 <PID>
```

If systemd service:

```bash
sudo systemctl stop <service>
```

If another valid app uses it:

```text
Change new app port to 8081 or required port.
```

Interview line:

```text
Two processes cannot listen on the same IP and port. I identify which process is using 8080, verify whether it is expected, then either stop the old process or change the new application's port.
```

---

## 37. Service Failed to Start

Commands:

```bash
systemctl status myapp
journalctl -u myapp -n 100
journalctl -u myapp -xe
sudo systemctl restart myapp
sudo ss -tulnp | grep ':8080'
df -h
```

Possible causes:

```text
Port already in use
Config error
Permission denied
Environment variable missing
File missing
Disk full
DB connection failed
Wrong service user
```

Interview line:

```text
For service startup failure, systemctl tells service state, but journalctl tells the actual reason. I check both before restarting again.
```

---

## 38. Process Not Getting Killed

Commands:

```bash
ps -o pid,ppid,stat,cmd -p <PID>
kill <PID>
kill -9 <PID>
```

If D state:

```bash
df -h
mount
dmesg | tail -50
```

If zombie:

```bash
ps -o pid,ppid,stat,cmd -p <zombie_pid>
ps -p <PPID> -f
```

Interview line:

```text
If kill -9 does not work, I check process state. D state usually means storage I/O wait, and Z state means zombie process. The fix depends on process state.
```

---

## 39. Disk Full

Commands:

```bash
df -h
du -sh /* 2>/dev/null
du -sh /var/* 2>/dev/null
find / -type f -size +500M 2>/dev/null
sudo lsof | grep deleted
```

Solutions:

```text
Clean old logs/cache/build artifacts
Truncate active log files
Restart process holding deleted file
Increase disk size if required
Set log rotation
```

---

## 40. Inode Full

Commands:

```bash
df -i
find /tmp -type f | wc -l
find /var/log -type f | wc -l
find /var -xdev -type f | wc -l
```

Solutions:

```text
Remove unnecessary small files
Clean temp/cache/session files
Fix application generating too many files
Improve log rotation/cleanup
```

---

## 41. Application Cannot Write Logs

Commands:

```bash
ls -ld /var/log/myapp
ls -l /var/log/myapp/app.log
ps -o pid,user,group,cmd -p <PID>
df -h
df -i
mount | grep " ro,"
journalctl -u myapp -n 100
```

Possible causes:

```text
Directory missing
Wrong ownership
Wrong permissions
Disk full
Inode full
Read-only filesystem
Wrong log path
```

Fix:

```bash
sudo mkdir -p /var/log/myapp
sudo chown -R appuser:appuser /var/log/myapp
sudo chmod 750 /var/log/myapp
```

---

## 42. Application Cannot Read Config

Commands:

```bash
ls -l /etc/myapp/config.yml
ls -ld /etc/myapp
cat /etc/myapp/config.yml
systemctl cat myapp
journalctl -u myapp -n 100
```

Check:

```text
File exists?
Correct path?
Correct permissions?
Service user can read?
Environment file correct?
WorkingDirectory correct?
```

---

# Final Interview Summary

## Linux Debugging Mindset

```text
I follow a layered debugging approach.

First I understand the issue and scope. Then I check whether the service is running, whether the process exists, whether the expected port is listening, and whether the application responds locally.

If local checks fail, I check application logs, systemd logs, CPU, memory, disk, inode usage, permissions, and dependencies.

If local checks pass but users cannot access the app, I check firewall, security group, load balancer, DNS, routing, and external network path.

I avoid directly restarting or killing processes without checking logs and impact, especially in production.
```

## Most Important Commands

```bash
# process
ps aux
ps -ef
pgrep -a <name>
pstree -p
ps -o pid,ppid,user,stat,%cpu,%mem,cmd -p <PID>

# service
systemctl status <service>
systemctl restart <service>
journalctl -u <service> -n 100
journalctl -u <service> -f

# CPU/memory
top
uptime
nproc
free -h
ps aux --sort=-%cpu | head
ps aux --sort=-%mem | head

# port/network local
ss -tulnp
sudo ss -tulnp | grep ':8080'
sudo lsof -i :8080
curl -v localhost:8080
nc -vz <host> <port>

# disk/filesystem
df -h
df -i
du -sh /path
du -sh /path/* 2>/dev/null
find / -type f -size +500M 2>/dev/null
lsblk
mount
findmnt
dmesg | tail -50

# logs
tail -n 100 /var/log/myapp/app.log
tail -f /var/log/myapp/app.log
grep -Ei "error|failed|exception|timeout|denied|refused" /var/log/myapp/app.log
less /var/log/myapp/app.log
zgrep -i "error" /var/log/myapp/app.log.2.gz

# permissions/users
whoami
id
groups
ls -l
ls -ld
chmod 755 file
chmod 644 file
chown user:group file
chown -R user:group directory
sudo -l

# links/inodes
ls -li
ln file hardlink
ln -s file softlink
sudo lsof | grep deleted
```

## Final One-Line Interview Answer

```text
As a DevOps engineer, I debug Linux issues by checking service status, process state, logs, CPU, memory, disk, inode usage, permissions, ports, and dependencies. I isolate whether the issue is at OS level, application level, filesystem level, or network level, then apply the safest fix and verify using logs, health checks, and system metrics.
```
