#!/bin/zsh
# Usage: ./try.sh [rupees] [payee]   Starts the virtual phone if needed, opens PaisaPing, sends a pretend bank SMS.
S=/opt/homebrew/share/android-commandlinetools
adb=($S/platform-tools/adb -e)
amount=${1:-25}; payee=${2:-TEA STALL}
cd "${0:A:h}"
if ! $adb get-state >/dev/null 2>&1; then
  echo "Starting the virtual phone..."
  mkdir -p build
  nohup $S/emulator/emulator -avd chillar -no-snapshot >build/emu.txt 2>&1 </dev/null &!
fi
for i in {1..80}; do
  [[ "$($adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]] && break
  sleep 1
done
(( i < 80 )) || { echo "The virtual phone did not start. See build/emu.txt"; exit 1; }
$adb shell pm path app.paisaping >/dev/null 2>&1 || $adb install PaisaPing.apk
$adb shell cmd notification allow_listener app.paisaping/app.paisaping.PaymentListener
$adb shell am start -W -n app.paisaping/.MainActivity >/dev/null 2>&1
sleep 3
$adb emu sms send VM-HDFCBK "Rs.$amount debited from A/c XX12 to $payee. Ref $(date +%y%m%d%H%M%S)" >/dev/null
echo "Sent: Rs $amount to $payee. Watch the phone and listen."
