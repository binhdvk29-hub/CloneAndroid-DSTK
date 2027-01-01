package com.volam.cloneandroid.worker

object SlotProtocol {
    // Coordinator -> SlotWorker
    const val CMD_REGISTER_CLIENT = 1
    const val CMD_START = 2
    const val CMD_STOP = 3
    const val CMD_PUSH_AUTO = 4
    const val CMD_RUN_TRANSFER = 5
    const val CMD_RUN_CLAIM_MAIL = 6
    const val CMD_SCAN_CHAR_NAME = 7
    const val CMD_FREE_RAM = 8
    const val CMD_EXPORT_INSPECT_SESSION = 9
    const val CMD_KILL_PROCESS = 10
    const val CMD_RELOAD = 11
    const val CMD_SEND_GOLD_MAIL = 12
    const val CMD_VUOT_AI_ACTION = 13
    const val CMD_ATTACH_SURFACE = 14
    const val CMD_DETACH_SURFACE = 15
    const val CMD_SET_RENDER_MODE = 16
    const val CMD_TOUCH_EVENT = 17
    const val CMD_COMMIT_INPUT = 18

    // SlotWorker -> Coordinator
    const val EVT_STATUS = 101
    const val EVT_BRIDGE_MSG = 102
    const val EVT_SNAPSHOT = 103
    const val EVT_TRANSFER_RESULT = 104
    const val EVT_CLAIM_RESULT = 105
    const val EVT_SCAN_NAME_RESULT = 106
    const val EVT_INSPECT_SESSION = 107
    const val EVT_STOPPED = 108
    const val EVT_VUOT_AI_RESULT = 109
    const val EVT_SURFACE_PACKAGE = 110

    const val KEY_ACCOUNT_ID = "accountId"
    const val KEY_USERNAME = "username"
    const val KEY_PASSWORD = "password"
    const val KEY_CHAR_NAME = "charName"
    const val KEY_ROLE = "role"
    const val KEY_GAME_URL = "gameUrl"
    const val KEY_PROXY_URL = "proxyUrl"
    const val KEY_PROXY_USER = "proxyUser"
    const val KEY_PROXY_PASS = "proxyPass"
    const val KEY_AUTO_CONFIG = "autoConfig"
    const val KEY_TRANSFER_CONFIG = "transferConfig"
    const val KEY_SNAPSHOT = "snapshot"
    const val KEY_SNAPSHOT_PATH = "snapshotPath"
    const val KEY_TAB_INDEX = "tabIndex"
    const val KEY_FPS_MS = "fpsMs"
    const val KEY_BLOCK_ASSETS = "blockAssets"
    const val KEY_LIGHT_CANVAS = "lightCanvas"
    const val KEY_SOFT_RELOAD_MIN = "softReloadMin"
    const val KEY_USE_MULTI_PROFILE = "useMultiProfile"
    const val KEY_DEVICE_SEED = "deviceSeed"
    const val KEY_IMMEDIATE = "immediate"
    const val KEY_MANUAL = "manual"
    const val KEY_GRACEFUL_LOGOUT = "gracefulLogout"
    const val KEY_ENABLE_UY_THAC = "enableUyThac"
    const val KEY_UY_THAC_STARTED = "uyThacStarted"
    const val KEY_REQUEST_ID = "requestId"
    const val KEY_TARGET_MAIN_CHAR = "targetMainChar"
    const val KEY_MAIL_NOTE = "mailNote"

    const val KEY_STATUS = "status"
    const val KEY_PHASE = "phase"
    const val KEY_ERROR = "error"
    const val KEY_GOLD = "gold"
    const val KEY_KNB = "knb"
    const val KEY_MAP_NAME = "mapName"
    const val KEY_ACTION_STATUS = "actionStatus"
    const val KEY_PROXY_DEAD = "proxyDead"
    const val KEY_STALL_ALERT = "stallAlert"
    const val KEY_HEAP_MB = "heapMb"
    const val KEY_AUTO_INSTALLED = "autoInstalled"
    const val KEY_PAYLOAD = "payload"
    const val KEY_COOKIES = "cookies"
    const val KEY_LOCAL_JSON = "localJson"
    const val KEY_SESSION_JSON = "sessionJson"
    const val KEY_VUOT_AI_OP = "vuotAiOp"
    const val KEY_VUOT_AI_PAYLOAD = "vuotAiPayload"
    const val KEY_HOST_TOKEN = "hostToken"
    const val KEY_DISPLAY_ID = "displayId"
    const val KEY_WIDTH = "width"
    const val KEY_HEIGHT = "height"
    const val KEY_ACTIVE_VISIBLE = "activeVisible"
    const val KEY_SURFACE_PACKAGE = "surfacePackage"
    const val KEY_PANE_WIDTH_DP = "paneWidthDp"
    const val KEY_SURFACE_GEN = "surfaceGen"
    const val KEY_VIEW_MODE = "viewMode"
    const val KEY_PROFILE_FALLBACK = "profileFallback"
    const val KEY_MOTION_EVENT = "motionEvent"
    const val KEY_CLEAR_CACHE = "clearCache"
    const val KEY_INPUT_TEXT = "inputText"
    const val KEY_INPUT_SUBMIT = "inputSubmit"
}
