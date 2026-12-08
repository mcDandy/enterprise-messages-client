#!/bin/bash

if [[ "${1:-}" == "--help" || "${1:-}" == "-h" ]]; then
    cat <<'HELP'
Usage: ./launch_emulators.sh COMMAND [DEVICE_ID|--no-emu-startup]

Test and build commands:
  goal:test:all                    Run JVM unit and integration tests
  goal:test:android                Run all connected-device instrumentation tests
  goal:test:e2e-send               Run the two-emulator message flow
  goal:test:keyRotation            Run the two-emulator channel-key rotation flow
  goal:build                       Install the app and Android test package
  goal:build:javadocs               Generate application JavaDocs

Focused instrumentation commands:
  goal:test:appContext
  goal:test:login                  goal:test:registerScreen
  goal:test:navigation              goal:test:sendMessage
  goal:test:createServer            goal:test:emptyServerName
  goal:test:createChannel           goal:test:addChannelMember
  goal:test:emptyChannelName        goal:test:changeDisplayName
  goal:test:logout                  goal:test:settingsLoggedOut
  goal:test:settingsEditNameDialog  goal:test:settingsIdentityResetCancel
  goal:test:androidStorageLegacyType
  goal:test:androidStorageKeyStore
  goal:test:notificationChannel     goal:test:notificationUnreadCount
  goal:test:localNetworkPermission
  goal:test:publicNetworkPermission
  goal:test:networkHostnamePermission
  goal:test:cryptoKeyAgreement
  goal:test:cryptoRejectsInvalidPeerKey

Other commands:
  goal:list:tasks                   List Gradle tasks
  goal:uninstallAll                 Uninstall the app from connected devices
  goal:emu:destroy                  Stop the configured emulators
  goal:emu:clean                    Stop and remove the configured emulators
  goal:logcat:create:emu1            Follow app logs from emulator-5554
  goal:logcat:create:emu2            Follow app logs from emulator-5556
  goal:logcats:term TERMINAL         Open logcat windows using TERMINAL

Arguments:
  DEVICE_ID                        Device for a focused instrumentation test
  --no-emu-startup                 Skip automatic emulator startup (uses the
                                   default device for a focused test)

Run this script from the project root. Android commands require the configured
Android SDK and emulator names expected by this script. E2E commands also need
the configured test accounts and backend data.
HELP
    exit 0
fi

# Could also be a Gradle script
# Tests are based on a very specific environment configuration.
# Please thoroughly read and understand this script and change any values to match your environment (emulator names, device IDs, test data, etc.), if you wish to run the tests on your own machine.
# The script is designed to be run from the root of the project directory.
# The Android SDK must be installed and the ANDROID_HOME and ANDROID_SDK_ROOT environment variables must be set to the correct paths.
# Due to the nature of the E2E tests, and non-deterministic behavior of the Android emulator, sporadic test failures may occur.
# If you encounter a failure, please re-run the tests to verify if the failure is reproducible.

echo "starting automatic emulator testing for Android"

# setup ANDROID_HOME
# setup ANDROID_SDK_ROOT
# setup adb path
echo "setup ENV"
export ANDROID_HOME=./Android/Sdk
export ANDROID_SDK_ROOT=$ANDROID_HOME

echo "setup tool aliases"
android="./Library/Android/sdk/cmdline-tools/latest/bin/android"
adb="./Android/Sdk/platform-tools/adb"
test_package="cz.mkdaniel.enterprisemessenger.test"
test_runner="androidx.test.runner.AndroidJUnitRunner"
test_component="${test_package}/${test_runner}"
script_status=0

echo "preparing gradlew"
chmod 0766 gradlew

run_instrumented_test() {
    local class_name="$1"
    local method_name="$2"
    local device="${3:-emulator-5554}"
    if [[ "$device" == "--no-emu-startup" ]]; then
        device="emulator-5554"
    fi

    if ! ./gradlew installDebug installDebugAndroidTest; then
        return 1
    fi

    "$adb" -s "$device" shell am instrument -w \
        -e class "cz.mkdaniel.enterprisemessenger.${class_name}#${method_name}" \
        "$test_component"
}

if [[ $1 == "goal:test:all" ]];
then
    echo "running all JVM unit and integration tests (excluding instrumentation tests)"
    ./gradlew :app:testDebugUnitTest --rerun-tasks
    test_status=$?

    echo "reverting gradlew"
    chmod 0666 gradlew

    exit "$test_status"
fi

if [[ $1 == "goal:build:javadocs" ]];
then
    echo "generating application JavaDocs"
    ./gradlew :app:generateJavadocs
    javadoc_status=$?

    echo "reverting gradlew"
    chmod 0666 gradlew

    exit "$javadoc_status"
fi

if [[ $1 == "goal:uninstallAll" ]];
then
    echo "uninstalling the application from all connected devices"
    ./gradlew uninstallAll
    uninstall_status=$?

    echo "reverting gradlew"
    chmod 0666 gradlew

    exit "$uninstall_status"
fi

echo "verify tools"
$android --version
$adb --version

if [[ $1 == "goal:list:tasks" ]];
then
    echo "listing gradlew tasks"
    ./gradlew tasks

    echo "reverting gradlew"
    chmod 0666 gradlew

    exit
fi

# setup emus, if user wishes to run tests on emulators, we will start them up
if [[ -z "${2:-}" || "$2" != "--no-emu-startup" ]] # $2 && $2 -ne "--no-emu-startup"
then
    echo "starting 2 emulators"

    $android emulator create small_phone
    $android emulator create medium_phone
    $android emulator start small_phone
    $android emulator start medium_phone
fi

if [[ $1 == "goal:build" ]];
then
    echo "building, installing, and testing the appliction code"

    ./gradlew installDebug
    ./gradlew installDebugAndroidTest
fi

if [[ $1 == "goal:test:android" ]];
then
    echo "launching androidTests"

    ./gradlew connectedDebugAndroidTest
fi

case "$1" in
    "goal:test:appContext")
        run_instrumented_test "AppContextInstrumentedTest" "useAppContext" "$2" ||
            script_status=1
        ;;
    "goal:test:login")
        run_instrumented_test "AuthenticationInstrumentedTest" "login_success" "$2" ||
            script_status=1
        ;;
    "goal:test:registerScreen")
        run_instrumented_test "AuthenticationInstrumentedTest" "register_screen_opens" "$2" ||
            script_status=1
        ;;
    "goal:test:navigation")
        run_instrumented_test "NavigationInstrumentedTest" "select_channel_success" "$2" ||
            script_status=1
        ;;
    "goal:test:sendMessage")
        run_instrumented_test "MessagingInstrumentedTest" "send_message_success" "$2" ||
            script_status=1
        ;;
    "goal:test:createServer")
        run_instrumented_test "ServerManagementInstrumentedTest" "create_server_success" "$2" ||
            script_status=1
        ;;
    "goal:test:emptyServerName")
        run_instrumented_test "ServerManagementInstrumentedTest" "empty_server_name_is_rejected" "$2" ||
            script_status=1
        ;;
    "goal:test:createChannel")
        run_instrumented_test "ChannelManagementInstrumentedTest" "create_channel_success" "$2" ||
            script_status=1
        ;;
    "goal:test:addChannelMember")
        run_instrumented_test "ChannelManagementInstrumentedTest" "add_member_to_channel_success" "$2" ||
            script_status=1
        ;;
    "goal:test:emptyChannelName")
        run_instrumented_test "ChannelManagementInstrumentedTest" "empty_channel_name_is_rejected" "$2" ||
            script_status=1
        ;;
    "goal:test:changeDisplayName")
        run_instrumented_test "AccountSettingsInstrumentedTest" "change_display_name_success" "$2" ||
            script_status=1
        ;;
    "goal:test:logout")
        run_instrumented_test "AccountSettingsInstrumentedTest" "logout_success" "$2" ||
            script_status=1
        ;;
    "goal:test:settingsLoggedOut")
        run_instrumented_test "SettingsFragmentInstrumentedTest" "loggedOutSettingsHidesCachedProfileValues" "$2" ||
            script_status=1
        ;;
    "goal:test:settingsEditNameDialog")
        run_instrumented_test "SettingsFragmentInstrumentedTest" "displayNameDialogCanBeCancelledWithoutSubmitting" "$2" ||
            script_status=1
        ;;
    "goal:test:settingsIdentityResetCancel")
        run_instrumented_test "SettingsFragmentInstrumentedTest" "identityResetRequiresConfirmationAndCanBeCancelled" "$2" ||
            script_status=1
        ;;
    "goal:test:androidStorageLegacyType")
        run_instrumented_test "AndroidStorageIntegrationTest" "sharedPreferencesSinkDropsLegacyTypeMismatches" "$2" ||
            script_status=1
        ;;
    "goal:test:androidStorageKeyStore")
        run_instrumented_test "AndroidStorageIntegrationTest" "sealedValueCanBeOpenedByANewStoreUsingTheAndroidKeyStore" "$2" ||
            script_status=1
        ;;
    "goal:test:notificationChannel")
        run_instrumented_test "NotificationHelperInstrumentedTest" "createsTheExpectedNotificationChannel" "$2" ||
            script_status=1
        ;;
    "goal:test:notificationUnreadCount")
        run_instrumented_test "NotificationHelperInstrumentedTest" "channelUnreadCountIncrementsAndResetsWhenOpened" "$2" ||
            script_status=1
        ;;
    "goal:test:localNetworkPermission")
        run_instrumented_test "LocalNetworkPermissionInstrumentedTest" "classifiesPrivateAndLinkLocalAddressesAsLocal" "$2" ||
            script_status=1
        ;;
    "goal:test:publicNetworkPermission")
        run_instrumented_test "LocalNetworkPermissionInstrumentedTest" "doesNotRequestLocalAccessForPublicAddressesOrLoopback" "$2" ||
            script_status=1
        ;;
    "goal:test:networkHostnamePermission")
        run_instrumented_test "LocalNetworkPermissionInstrumentedTest" "treatsHostnamesConservativelyButIgnoresBlankInput" "$2" ||
            script_status=1
        ;;
    "goal:test:cryptoKeyAgreement")
        run_instrumented_test "CryptoManagerKeyAgreementInstrumentedTest" "derivesStableSecretFromAValidPeerPublicKey" "$2" ||
            script_status=1
        ;;
    "goal:test:cryptoRejectsInvalidPeerKey")
        run_instrumented_test "CryptoManagerKeyAgreementInstrumentedTest" "rejectsEmptyAndMalformedPeerPublicKeys" "$2" ||
            script_status=1
        ;;
esac

if [[ $1 == "goal:test:e2e-send" ]];
then
    echo "launching multi-emulator tests"

    ./gradlew installDebug installDebugAndroidTest

    $adb -s emulator-5556 shell am instrument -w \
	-e class cz.mkdaniel.enterprisemessenger.TwoEmulatorMessageFlowTest#twoEmulatorMessageFlow \
	-e role receiver \
	-e runId run-001 \
	-e username second \
    	-e password secret \
	-e serverName "test_servver" \
	-e channelName "test" \
	"$test_component" &
    receiver_pid=$!
    $adb -s emulator-5554 shell am instrument -w \
	-e class cz.mkdaniel.enterprisemessenger.TwoEmulatorMessageFlowTest#twoEmulatorMessageFlow \
	-e username first \
    	-e password secret \
	-e serverName "test_servver" \
	-e role sender \
    	-e runId run-001 \
	-e channelName "test" \
	"$test_component"
    sender_status=$?
    wait "$receiver_pid"
    receiver_status=$?
    if [[ $sender_status -ne 0 || $receiver_status -ne 0 ]];
    then
        echo "two-emulator message flow failed"
        script_status=1
    fi
fi

if [[ $1 == "goal:test:keyRotation" ]];
then
    echo "launching the two-emulator channel key rotation test"
    run_id="key-rotation-$(date +%s%N)"

    ./gradlew installDebug installDebugAndroidTest

    $adb -s emulator-5554 shell am instrument -w \
	-e class cz.mkdaniel.enterprisemessenger.ChannelKeyRotationTest#channelKeyRotationAfterAddAndRemove \
	-e role administrator \
	-e runId "$run_id" \
	-e username first \
	-e password secret \
	-e memberUserId 11 \
	"$test_component" &
    administrator_pid=$!

    $adb -s emulator-5556 shell am instrument -w \
	-e class cz.mkdaniel.enterprisemessenger.ChannelKeyRotationTest#channelKeyRotationAfterAddAndRemove \
	-e role member \
	-e runId "$run_id" \
	-e username second \
	-e password secret \
	"$test_component" &

    member_pid=$!
    wait "$administrator_pid"
    administrator_status=$?
    wait "$member_pid"
    member_status=$?
    if [[ $administrator_status -ne 0 || $member_status -ne 0 ]];
    then
        echo "two-emulator key rotation test failed"
        script_status=1
    fi
fi

if [[ $1 == "goal:logcats:term" ]];
then
    TERM_EMU=$2

    echo "starting logcats with $TERM_EMU as background jobs"

    $TERM_EMU -e bash -c 'export ANDROID_HOME=./Android/Sdk; export ANDROID_SDK_ROOT=$ANDROID_HOME; ./Android/Sdk/platform-tools/adb -s emulator-5554 logcat *:S WebSocketClient:* CryptoManager:* ServerConnectionManager:* -T 1' &
    $TERM_EMU -e bash -c 'export ANDROID_HOME=./Android/Sdk; export ANDROID_SDK_ROOT=$ANDROID_HOME; ./Android/Sdk/platform-tools/adb -s emulator-5556 logcat *:S WebSocketClient:* CryptoManager:* ServerConnectionManager:* -T 1' &
fi

if [[ $1 == "goal:logcat:create:emu1" ]];
then
    $adb -s emulator-5554 logcat *:S WebSocketClient:* ServerConnectionManager:* CryptoManager:* -T 1
fi

if [[ $1 == "goal:logcat:create:emu2" ]];
then
    $adb -s emulator-5556 logcat *:S WebSocketClient:* ServerConnectionManager:* CryptoManager:* -T 1
fi

echo "reverting gradlew"
chmod 0666 gradlew

if [[ $1 == "goal:emu:destroy" ]];
then
    echo "attempting to close/stop 2 emulators"

    $android emulator stop small_phone
    $android emulator stop medium_phone
fi

# hard destroy / force
if [[ $1 == "goal:emu:clean" ]];
then
    echo "attempting to stop and remove 2 emulators"

    $android emulator stop small_phone
    $android emulator stop medium_phone
    $android emulator remove small_phone
    $android emulator remove medium_phone
fi

echo "done, exiting"
exit "$script_status"
