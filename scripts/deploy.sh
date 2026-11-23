#!/bin/bash
# Builds the WAR and deploys it to the WildFly on the Azure VM (FBCProd). Run from Git Bash in the repo:
#
#   scripts/deploy.sh prod                 test, package, back up the database, undeploy + deploy, check it is up
#   scripts/deploy.sh prod --dry-run       build and test only; says what it would do, touches nothing on the VM
#   scripts/deploy.sh prod --rollback      undeploy, then deploy the WAR that was running before the last deploy
#   options: --skip-tests  --no-backup  --yes (do not ask before deploying)
#
# WHY undeploy THEN deploy (never a hot replace): replacing a running deployment has left several copies of the
# persistent EJB timer (ActivityProcessJob) running before. After every deploy this script counts the timers: it must be 1.
#
# Settings (key path, host) live in scripts/deploy.local.env, which git ignores. See scripts/deploy.local.env.example.
# What is deployed is the working tree as built, not only what is committed: the script tells you if there are uncommitted changes.
set -euo pipefail
cd "$(dirname "$0")/.."

TARGET="${1:-}"
[ "$TARGET" = "prod" ] || { echo "Usage: scripts/deploy.sh prod [--dry-run|--rollback] [--skip-tests] [--no-backup] [--yes]" >&2; exit 2; }
shift
DRY=0; ROLLBACK=0; SKIP_TESTS=0; NO_BACKUP=0; YES=0
for arg in "$@"; do
  case "$arg" in
    --dry-run) DRY=1 ;; --rollback) ROLLBACK=1 ;; --skip-tests) SKIP_TESTS=1 ;; --no-backup) NO_BACKUP=1 ;; --yes) YES=1 ;;
    *) echo "Unknown option: $arg" >&2; exit 2 ;;
  esac
done

say() { printf '\n== %s\n' "$*"; }
die() { printf '\nSTOPPED: %s\n' "$*" >&2; exit 1; }

CONFIG=scripts/deploy.local.env
[ -f "$CONFIG" ] || die "Missing $CONFIG. Copy scripts/deploy.local.env.example and fill it in."
# shellcheck disable=SC1090
source "$CONFIG"
[ -n "${VM_KEY:-}" ] && [ -f "$VM_KEY" ] || die "VM_KEY in $CONFIG is not a file that exists."
[ -n "${VM_HOST:-}" ] && [[ "$VM_HOST" != *"<"* ]] || die "Fill in VM_HOST in $CONFIG."
VM_USER="${VM_USER:-azureuser}"
HEALTH_URL="${HEALTH_URL:-http://127.0.0.1:8080/}"
REMOTE_DIR=/var/tmp/fbc-deploy          # readable by the wildfly user (the home folder is not)
CLI="sudo -n -u wildfly /opt/wildfly/bin/jboss-cli.sh -c"
TIMER_PATH="/deployment=bootcamp.war/subsystem=ejb3/singleton-bean=ActivityProcessJob/service=timer-service/timer"

ssh_vm() { ssh -i "$VM_KEY" -o StrictHostKeyChecking=accept-new -o ConnectTimeout=20 "$VM_USER@$VM_HOST" "$@"; }
scp_vm() { scp -i "$VM_KEY" -o StrictHostKeyChecking=accept-new "$@"; }

# Undeploys the running copy, deploys the WAR at $1 (a path on the VM), then checks it came back with ONE timer.
# Returns non-zero (instead of exiting) when something is wrong, so the caller can roll back automatically.
# Every step has its own "|| return 1" because set -e does not apply inside a function used as an if condition.
swap_deployment() {
  local war="$1"
  ssh_vm "set -e
    $CLI --command='deployment-info' | grep -q 'bootcamp.war' && $CLI --command='undeploy bootcamp.war' || echo 'nothing was deployed'
    $CLI --command='deploy $war --name=bootcamp.war --runtime-name=bootcamp.war'
    $CLI --command='deployment-info'" || { echo "The deploy command failed." >&2; return 1; }
  say "Waiting for the app to answer"
  ssh_vm "for i in \$(seq 1 60); do code=\$(curl -s -o /dev/null -w '%{http_code}' $HEALTH_URL || true); [ \"\$code\" = 200 ] && echo \"app answers: HTTP \$code\" && exit 0; sleep 3; done; echo 'app did not answer 200 in 3 minutes' >&2; exit 1" \
    || { echo "The app did not come back. Look: ssh in, then: sudo tail -100 /opt/wildfly/standalone/log/server.log" >&2; return 1; }
  say "Counting timers (must be exactly 1)"
  local timers
  timers=$(ssh_vm "$CLI --command='ls $TIMER_PATH' 2>&1 | grep -c -E '^[0-9a-f]{8}-' || true") || return 1
  echo "timers: $timers"
  [ "$timers" = "1" ] || { echo "Expected 1 ActivityProcessJob timer but found $timers." >&2; return 1; }
}

# Deploys a new WAR; if anything is wrong, puts the previous WAR back so production is not left down.
swap_with_auto_rollback() {
  local war="$1"
  if swap_deployment "$war"; then
    return 0
  fi
  say "The new version failed. Rolling back to the previous WAR automatically"
  if ssh_vm "test -s $REMOTE_DIR/bootcamp.prev.war" && swap_deployment "$REMOTE_DIR/bootcamp.prev.war"; then
    die "The new version failed its checks and the PREVIOUS version is running again. Look at the log: sudo tail -200 /opt/wildfly/standalone/log/server.log"
  fi
  die "The new version failed AND the automatic rollback did not work. Production may be down. ssh in and check: sudo -u wildfly /opt/wildfly/bin/jboss-cli.sh -c --command=deployment-info"
}

if [ "$ROLLBACK" = 1 ]; then
  say "Rolling back to the previous WAR"
  ssh_vm "test -f $REMOTE_DIR/bootcamp.prev.war" || die "There is no previous WAR on the VM to go back to."
  swap_deployment "$REMOTE_DIR/bootcamp.prev.war" || die "The rollback did not come up cleanly. Check the log: sudo tail -200 /opt/wildfly/standalone/log/server.log"
  echo; echo "Rolled back. If the version you rolled back from changed the database (startup DDL), restore the nightly dump if the old one will not run."
  exit 0
fi

# --- build
say "Building ($([ "$SKIP_TESTS" = 1 ] && echo tests skipped || echo with tests))"
# grep -v exits 1 when there is nothing to show (a clean tree), which with pipefail would end the script silently
UNCOMMITTED=$({ git status --porcelain | grep -v '^??' || true; } | wc -l | tr -d ' ')
[ "$UNCOMMITTED" = 0 ] || echo "Note: $UNCOMMITTED tracked file(s) have uncommitted changes. They ARE included in this build."
if [ "$SKIP_TESTS" = 1 ]; then mvn -q -DskipTests package; else mvn -q package; fi
WAR=target/bootcamp.war
[ -f "$WAR" ] || die "$WAR was not built."
echo "built $WAR ($(stat -c%s "$WAR") bytes) from $(git rev-parse --short HEAD)$([ "$UNCOMMITTED" = 0 ] || echo ' + uncommitted changes')"

if [ "$DRY" = 1 ]; then
  say "Dry run: would back up the database, copy the WAR, undeploy, deploy, check 1 timer. Nothing was changed on the VM."
  exit 0
fi

if [ "$YES" = 0 ]; then
  read -r -p "Deploy this build to PRODUCTION now? Type 'deploy' to continue: " answer
  [ "$answer" = "deploy" ] || die "Not confirmed."
fi

# --- database backup (startup DDL can change tables on deploy)
if [ "$NO_BACKUP" = 0 ]; then
  say "Backing up the database on the VM"
  ssh_vm "sudo -n /usr/local/sbin/fbc-mysql-backup" || die "The backup failed, so I did not deploy. (Use --no-backup to skip it.)"
fi

# --- copy, keeping the WAR that is being replaced so --rollback has something to go back to
say "Copying the WAR to the VM"
ssh_vm "set -e
  sudo -n install -d -o $VM_USER -g $VM_USER -m 777 $REMOTE_DIR
  # Always keep what is running right now as the rollback target: ask WildFly for its own copy of the deployed WAR.
  sudo -n rm -f $REMOTE_DIR/bootcamp.prev.war
  $CLI --command='attachment save --operation=/deployment=bootcamp.war:read-content --file=$REMOTE_DIR/bootcamp.prev.war' \
    || echo 'WARNING: could not save the running WAR, so --rollback will not be possible this time'
  sudo -n chown $VM_USER:$VM_USER $REMOTE_DIR/*.war 2>/dev/null || true
  rm -f $REMOTE_DIR/bootcamp.war"
scp_vm "$WAR" "$VM_USER@$VM_HOST:$REMOTE_DIR/bootcamp.war"
ssh_vm "chmod 644 $REMOTE_DIR/*.war"

say "Undeploy, then deploy"
swap_with_auto_rollback "$REMOTE_DIR/bootcamp.war"

say "Done"
echo "Deployed. Rollback: scripts/deploy.sh prod --rollback"
