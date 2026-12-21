/*
 * Questwave JNI adapter for the QSP 5.7.0 engine ("qsp-legacy").
 *
 * This file is NOT part of QSP. It is Questwave's own glue code. It implements
 * the "NativeMethodsLegacy" class of Questwave on top of the public QSP 5.7.0
 * default binding, with exactly the same Java surface as the QSP 5.9.5 adapter
 * (qsp-5.9.5/androidqspwrapper.c), so the player can drive either engine
 * through one interface.
 *
 * The 5.7.0 engine is LGPL-2.1-or-later; see README.md next to the sources.
 *
 * 5.7.0 has the same host callbacks as the old Questopia engine, so most of
 * this file is a thin mapping. Differences from the 5.9.5 adapter:
 *   - strings are NUL-terminated QSP_CHAR (16-bit) arrays, not QSPString;
 *   - the engine keeps "changed" flags for the main text, the additional
 *     text, the actions and the objects, so no content hashes are needed;
 *   - a game or a save is a UTF-16 text; the Java side hands us the raw bytes.
 */

#include <jni.h>
#include <limits.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <android/log.h>

/* QSP 5.7.0, default binding. declarations.h pulls in qsp_legacy_config.h,
 * bindings/bindings_config.h and bindings/default/qsp_default.h. */
#include "qsp/declarations.h"
#include "qsp/actions.h"
#include "qsp/callbacks.h"
#include "qsp/common.h"
#include "qsp/errors.h"
#include "qsp/game.h"
#include "qsp/objects.h"

/* QSP strings are passed to Java as jchar* without copying: both must be 16 bits. */
_Static_assert(sizeof(QSP_CHAR) == sizeof(jchar), "QSP_CHAR must have the size of jchar");

#define ADAPTER_TAG "QuestwaveQSP57"
#define ADAPTER_LOGE(...) __android_log_print(ANDROID_LOG_ERROR, ADAPTER_TAG, __VA_ARGS__)
#define ADAPTER_LOGI(...) __android_log_print(ANDROID_LOG_INFO, ADAPTER_TAG, __VA_ARGS__)

#define LEGACY_MAX_ACTIONS QSP_MAXACTIONS
#define LEGACY_MAX_OBJECTS QSP_MAXOBJECTS

/* ------------------------------------------------------------------------- */
/* Global state                                                              */
/* ------------------------------------------------------------------------- */

static JavaVM *g_vm;
static jobject g_callbacks;
static jclass g_callbacksClass;

static jmethodID g_mRefreshInt;
static jmethodID g_mShowPicture;
static jmethodID g_mSetTimer;
static jmethodID g_mShowMessage;
static jmethodID g_mPlayFile;
static jmethodID g_mIsPlayingFile;
static jmethodID g_mCloseFile;
static jmethodID g_mOpenGame;
static jmethodID g_mSaveGame;
static jmethodID g_mInputBox;
static jmethodID g_mGetMSCount;
static jmethodID g_mAddMenuItem;
static jmethodID g_mShowMenu;
static jmethodID g_mDeleteMenu;
static jmethodID g_mWait;
static jmethodID g_mCallbackException; /* optional: reports swallowed exceptions to Java */
static jmethodID g_mShowWindow;
static jmethodID g_mGetFileContents;
static jmethodID g_mChangeQuestPath;

static jclass g_actionClass;
static jfieldID g_actionName;
static jfieldID g_actionImage;

static jclass g_objectClass;
static jfieldID g_objectName;
static jfieldID g_objectImage;

static jclass g_errorClass;
static jfieldID g_errorLocName;
static jfieldID g_errorErrorNum;
static jfieldID g_errorIndex;
static jfieldID g_errorLine;

static jclass g_varsClass;
static jfieldID g_varsSuccess;
static jfieldID g_varsStringValue;
static jfieldID g_varsIntValue;

/* The engine reads no files itself: the game and everything it asks for
 * (OPENQST, INCLUDE) is read by Java. The adapter keeps the path of the
 * loaded game to resolve those requests and to report the quest directory. */
static QSP_CHAR *g_gamePath;
static QSP_CHAR *g_baseDir;

/* Menu selection, mirroring the QSPSelectMenuItem() flow. */
static int g_pendingMenuIndex;

/* ------------------------------------------------------------------------- */
/* Small helpers                                                             */
/* ------------------------------------------------------------------------- */

static size_t adapterLen(const QSP_CHAR *s)
{
    size_t length = 0;

    if (!s) return 0;
    while (s[length]) ++length;
    return length;
}

static JNIEnv *adapterEnv(void)
{
    JNIEnv *env = NULL;
    jint result;

    if (!g_vm) return NULL;
    result = (*g_vm)->GetEnv(g_vm, (void **)&env, JNI_VERSION_1_6);
    if (result == JNI_EDETACHED)
    {
        if ((*g_vm)->AttachCurrentThread(g_vm, &env, NULL) != JNI_OK)
            return NULL;
    }
    else if (result != JNI_OK)
    {
        return NULL;
    }
    return env;
}

static void adapterClearException(JNIEnv *env)
{
    jthrowable error;

    if (!(*env)->ExceptionCheck(env)) return;
    if (!g_callbacks || !g_mCallbackException)
    {
        (*env)->ExceptionDescribe(env);
        (*env)->ExceptionClear(env);
        ADAPTER_LOGE("Java exception in a QSP callback (see above)");
        return;
    }
    /* Hand the exception to Java so it reaches the player's own log (and the crash
     * breadcrumbs) with its stack, in release builds too, instead of vanishing. */
    error = (*env)->ExceptionOccurred(env);
    (*env)->ExceptionClear(env);
    ADAPTER_LOGE("Java exception in a QSP callback");
    if (error)
    {
        (*env)->CallVoidMethod(env, g_callbacks, g_mCallbackException, error);
        if ((*env)->ExceptionCheck(env))
        {
            (*env)->ExceptionDescribe(env);
            (*env)->ExceptionClear(env);
        }
        (*env)->DeleteLocalRef(env, error);
    }
}

/* True, with the exception cleared, if the last JNI call failed (out of memory, for
 * example). JNI calls made while an exception is pending are undefined behaviour. */
static int adapterJniFailed(JNIEnv *env)
{
    if (!(*env)->ExceptionCheck(env)) return 0;
    (*env)->ExceptionClear(env);
    return 1;
}

/* Builds a Java string from a QSP string. QSP_CHAR is a 16-bit code unit,
 * i.e. exactly a Java char, so no transcoding is needed. NULL becomes "". */
static jstring adapterNewString(JNIEnv *env, const QSP_CHAR *s)
{
    return (*env)->NewString(env, (const jchar *)(s ? s : (const QSP_CHAR *)u""),
                             (jsize)adapterLen(s));
}

/* Copies a Java string into a newly allocated, NUL-terminated QSP_CHAR
 * buffer. Caller frees. */
static QSP_CHAR *adapterCopyJavaString(JNIEnv *env, jstring js)
{
    jsize length;
    QSP_CHAR *buffer;

    if (!js) return NULL;

    length = (*env)->GetStringLength(env, js);
    buffer = (QSP_CHAR *)malloc(((size_t)length + 1) * sizeof(QSP_CHAR));
    if (!buffer) return NULL;

    (*env)->GetStringRegion(env, js, 0, length, (jchar *)buffer);
    buffer[length] = 0;
    return buffer;
}

static QSP_CHAR *adapterCopyString(const QSP_CHAR *s)
{
    size_t length = adapterLen(s);
    QSP_CHAR *buffer = (QSP_CHAR *)malloc((length + 1) * sizeof(QSP_CHAR));

    if (!buffer) return NULL;
    if (length) memcpy(buffer, s, length * sizeof(QSP_CHAR));
    buffer[length] = 0;
    return buffer;
}

/* ------------------------------------------------------------------------- */
/* Game file path handling                                                   */
/* ------------------------------------------------------------------------- */

static int adapterIsSeparator(QSP_CHAR ch)
{
    return ch == '/' || ch == '\\';
}

static QSP_CHAR *adapterDirName(const QSP_CHAR *path)
{
    size_t i;
    size_t length;
    size_t lastSeparator = (size_t)-1;

    if (!path) return NULL;
    for (i = 0; path[i]; ++i)
    {
        if (adapterIsSeparator(path[i])) lastSeparator = i;
    }
    length = i;
    (void)length;

    if (lastSeparator == (size_t)-1)
        return (QSP_CHAR *)calloc(1, sizeof(QSP_CHAR));

    if (lastSeparator == 0)
    {
        QSP_CHAR *root = (QSP_CHAR *)malloc(2 * sizeof(QSP_CHAR));
        if (!root) return NULL;
        root[0] = '/';
        root[1] = 0;
        return root;
    }

    {
        QSP_CHAR *dir = (QSP_CHAR *)malloc((lastSeparator + 1) * sizeof(QSP_CHAR));
        if (!dir) return NULL;
        memcpy(dir, path, lastSeparator * sizeof(QSP_CHAR));
        dir[lastSeparator] = 0;
        return dir;
    }
}

/* Whether the string already is a full path to something under g_baseDir. */
static int adapterStartsWithBaseDir(const QSP_CHAR *path)
{
    size_t length = adapterLen(g_baseDir);
    size_t pathLength = adapterLen(path);
    size_t i;

    while (length > 0 && adapterIsSeparator(g_baseDir[length - 1])) --length;

    if (pathLength <= length || !adapterIsSeparator(path[length]))
        return 0;

    for (i = 0; i < length; ++i)
    {
        if (path[i] != g_baseDir[i] &&
            !(adapterIsSeparator(path[i]) && adapterIsSeparator(g_baseDir[i])))
            return 0;
    }
    return 1;
}

/* Returns a newly allocated, NUL-terminated path with '/' separators, or NULL
 * for an empty name. A script string is always taken relative to the quest
 * directory, even with a leading separator ("/img/a.png" is a file of the
 * game). */
static QSP_CHAR *adapterResolvePath(const QSP_CHAR *file)
{
    size_t fileLength;
    size_t baseLength = 0;
    size_t i;
    size_t offset = 0;
    QSP_CHAR *result;
    const QSP_CHAR *start;
    int needsSeparator = 0;

    if (!file || !file[0]) return NULL;
    start = file;

    if (g_baseDir && g_baseDir[0] && !adapterStartsWithBaseDir(file))
    {
        while (*start && adapterIsSeparator(*start)) ++start;
        baseLength = adapterLen(g_baseDir);
        needsSeparator = !adapterIsSeparator(g_baseDir[baseLength - 1]);
    }
    fileLength = adapterLen(start);

    result = (QSP_CHAR *)malloc((baseLength + 1 + fileLength + 1) * sizeof(QSP_CHAR));
    if (!result) return NULL;

    if (baseLength) memcpy(result, g_baseDir, baseLength * sizeof(QSP_CHAR));
    offset = baseLength;
    if (needsSeparator) result[offset++] = '/';
    memcpy(result + offset, start, fileLength * sizeof(QSP_CHAR));
    offset += fileLength;
    result[offset] = 0;

    for (i = 0; i < offset; ++i)
        if (result[i] == '\\') result[i] = '/';
    return result;
}

/* Java gets full paths for media files, images and named save files (quest
 * directory + the string from the game script). Empty strings stay empty
 * ("close picture", "close all files", "no image"). Returns NULL only when
 * emptyAsNull is set and there is no file name at all. */
static jstring adapterNewPathString(JNIEnv *env, const QSP_CHAR *file, int emptyAsNull)
{
    QSP_CHAR *resolved = adapterResolvePath(file);
    jstring value;

    if (!resolved)
        return emptyAsNull ? NULL : adapterNewString(env, file);

    value = adapterNewString(env, resolved);
    free(resolved);
    return value;
}

/* ------------------------------------------------------------------------- */
/* Java callbacks (engine -> Java)                                           */
/* ------------------------------------------------------------------------- */

static void adapterCallShowPicture(const QSP_CHAR *file)
{
    JNIEnv *env = adapterEnv();
    jstring value;

    if (!env || !g_callbacks) return;
    value = adapterNewPathString(env, file, 0);
    (*env)->CallVoidMethod(env, g_callbacks, g_mShowPicture, value);
    (*env)->DeleteLocalRef(env, value);
    adapterClearException(env);
}

static void adapterCallSetTimer(int msecs)
{
    JNIEnv *env = adapterEnv();
    if (!env || !g_callbacks) return;
    (*env)->CallVoidMethod(env, g_callbacks, g_mSetTimer, (jint)msecs);
    adapterClearException(env);
}

static void adapterCallShowMessage(const QSP_CHAR *text)
{
    JNIEnv *env = adapterEnv();
    jstring value;

    if (!env || !g_callbacks) return;
    value = adapterNewString(env, text);
    (*env)->CallVoidMethod(env, g_callbacks, g_mShowMessage, value);
    (*env)->DeleteLocalRef(env, value);
    adapterClearException(env);
}

static void adapterCallPlayFile(const QSP_CHAR *file, int volume)
{
    JNIEnv *env = adapterEnv();
    jstring value;

    if (!env || !g_callbacks) return;
    value = adapterNewPathString(env, file, 0);
    (*env)->CallVoidMethod(env, g_callbacks, g_mPlayFile, value, (jint)volume);
    (*env)->DeleteLocalRef(env, value);
    adapterClearException(env);
}

static QSP_BOOL adapterCallIsPlayingFile(const QSP_CHAR *file)
{
    JNIEnv *env = adapterEnv();
    jstring value;
    jboolean result = JNI_FALSE;

    if (!env || !g_callbacks) return QSP_FALSE;
    value = adapterNewPathString(env, file, 0);
    result = (*env)->CallBooleanMethod(env, g_callbacks, g_mIsPlayingFile, value);
    (*env)->DeleteLocalRef(env, value);
    adapterClearException(env);
    return result == JNI_TRUE ? QSP_TRUE : QSP_FALSE;
}

static void adapterCallCloseFile(const QSP_CHAR *file)
{
    JNIEnv *env = adapterEnv();
    jstring value;

    if (!env || !g_callbacks) return;
    value = adapterNewPathString(env, file, 0);
    (*env)->CallVoidMethod(env, g_callbacks, g_mCloseFile, value);
    (*env)->DeleteLocalRef(env, value);
    adapterClearException(env);
}

/* OPENGAME / SAVEGAME statements: the engine passes the file name from the
 * script, or NULL when the player has to choose a file. */
static void adapterCallOpenGameStatus(const QSP_CHAR *file)
{
    JNIEnv *env = adapterEnv();
    jstring value;

    if (!env || !g_callbacks) return;
    value = adapterNewPathString(env, file, 1);
    (*env)->CallVoidMethod(env, g_callbacks, g_mOpenGame, value);
    if (value) (*env)->DeleteLocalRef(env, value);
    adapterClearException(env);
}

static void adapterCallSaveGameStatus(const QSP_CHAR *file)
{
    JNIEnv *env = adapterEnv();
    jstring value;

    if (!env || !g_callbacks) return;
    value = adapterNewPathString(env, file, 1);
    (*env)->CallVoidMethod(env, g_callbacks, g_mSaveGame, value);
    if (value) (*env)->DeleteLocalRef(env, value);
    adapterClearException(env);
}

/* Tells Java the directory of the loaded quest; that is how asset resolution
 * follows OPENQST. */
static void adapterCallChangeQuestPath(const QSP_CHAR *path)
{
    JNIEnv *env = adapterEnv();
    jstring value;

    if (!env || !g_callbacks || !path || !path[0] || !g_mChangeQuestPath) return;
    value = adapterNewString(env, path);
    if (!value) return;
    (*env)->CallVoidMethod(env, g_callbacks, g_mChangeQuestPath, value);
    (*env)->DeleteLocalRef(env, value);
    adapterClearException(env);
}

static void adapterCallInputBox(const QSP_CHAR *text, QSP_CHAR *buffer, int maxLen)
{
    JNIEnv *env = adapterEnv();
    jstring prompt;
    jstring input;

    buffer[0] = 0;
    if (!env || !g_callbacks) return;

    prompt = adapterNewString(env, text);
    input = (jstring)(*env)->CallObjectMethod(env, g_callbacks, g_mInputBox, prompt);
    (*env)->DeleteLocalRef(env, prompt);

    if ((*env)->ExceptionCheck(env))
    {
        (*env)->ExceptionDescribe(env);
        (*env)->ExceptionClear(env);
        return;
    }

    if (input)
    {
        jsize length = (*env)->GetStringLength(env, input);
        jsize copyLength = length < maxLen ? length : maxLen;
        (*env)->GetStringRegion(env, input, 0, copyLength, (jchar *)buffer);
        buffer[copyLength] = 0; /* the engine allocates maxLen + 1 characters */
        (*env)->DeleteLocalRef(env, input);
    }
}

static int adapterCallGetMSCount(void)
{
    JNIEnv *env = adapterEnv();
    jint result;

    if (!env || !g_callbacks) return 0;
    result = (*env)->CallIntMethod(env, g_callbacks, g_mGetMSCount);
    adapterClearException(env);
    return (int)result;
}

static int adapterCallShowMenu(QSPListItem *items, int count)
{
    JNIEnv *env = adapterEnv();
    int i;

    if (!env || !g_callbacks)
        return -1;

    (*env)->CallVoidMethod(env, g_callbacks, g_mDeleteMenu);
    adapterClearException(env);

    for (i = 0; i < count; ++i)
    {
        jstring name = adapterNewString(env, items[i].Name);
        jstring image = adapterNewPathString(env, items[i].Image, 0);
        (*env)->CallVoidMethod(env, g_callbacks, g_mAddMenuItem, name, image);
        (*env)->DeleteLocalRef(env, name);
        (*env)->DeleteLocalRef(env, image);
        adapterClearException(env);
    }

    g_pendingMenuIndex = -1;
    (*env)->CallVoidMethod(env, g_callbacks, g_mShowMenu);
    adapterClearException(env);
    return g_pendingMenuIndex;
}

static void adapterCallRefresh(QSP_BOOL isRedraw)
{
    JNIEnv *env = adapterEnv();
    (void)isRedraw;
    if (!env || !g_callbacks) return;
    (*env)->CallVoidMethod(env, g_callbacks, g_mRefreshInt);
    adapterClearException(env);
}

static void adapterCallSleep(int msecs)
{
    JNIEnv *env = adapterEnv();
    if (!env || !g_callbacks) return;
    (*env)->CallVoidMethod(env, g_callbacks, g_mWait, (jint)msecs);
    adapterClearException(env);
}

/* 5.7.0 already sends the enum index (0 actions, 1 objects, 2 additional
 * description, 3 input), which is what the Java side expects. */
static void adapterCallShowWindow(int type, QSP_BOOL toShow)
{
    JNIEnv *env = adapterEnv();

    if (!env || !g_callbacks) return;
    if (type < QSP_WIN_ACTS || type > QSP_WIN_INPUT) return;
    (*env)->CallVoidMethod(env, g_callbacks, g_mShowWindow,
                           (jint)type, toShow ? JNI_TRUE : JNI_FALSE);
    adapterClearException(env);
}

/* OPENQST / INCLUDE: Java reads the requested file and the adapter feeds it
 * to the engine. isAddLocs is false for OPENQST (a new game) and true for
 * INCLUDE (more locations for the current one). */
static void adapterLoadGameFile(const QSP_CHAR *file, QSP_BOOL isAddLocs)
{
    JNIEnv *env = adapterEnv();
    QSP_CHAR *resolved;
    QSP_CHAR *newGamePath = NULL;
    QSP_CHAR *newBaseDir = NULL;
    jstring javaPath;
    jbyteArray data;
    jsize length;
    char *buffer;

    if (!env || !g_callbacks) return;

    resolved = adapterResolvePath(file);
    if (!resolved)
    {
        qspSetError(QSP_ERR_CANTLOADFILE);
        return;
    }

    if (!isAddLocs)
    {
        /* OPENQST switches the game. Later relative requests must be resolved
         * against the newly opened file, not against the original one. */
        newGamePath = adapterCopyString(resolved);
        newBaseDir = adapterDirName(resolved);
    }
    javaPath = adapterNewString(env, resolved);
    data = (jbyteArray)(*env)->CallObjectMethod(env, g_callbacks, g_mGetFileContents, javaPath);
    (*env)->DeleteLocalRef(env, javaPath);
    free(resolved);

    if ((*env)->ExceptionCheck(env))
    {
        (*env)->ExceptionDescribe(env);
        (*env)->ExceptionClear(env);
        data = NULL;
    }

    if (!data)
    {
        ADAPTER_LOGE("Game file not found");
        free(newGamePath);
        free(newBaseDir);
        qspSetError(QSP_ERR_CANTLOADFILE);
        return;
    }

    length = (*env)->GetArrayLength(env, data);
    buffer = length > 0 ? (char *)malloc((size_t)length) : NULL;
    if (!buffer)
    {
        (*env)->DeleteLocalRef(env, data);
        free(newGamePath);
        free(newBaseDir);
        qspSetError(QSP_ERR_CANTLOADFILE);
        return;
    }

    (*env)->GetByteArrayRegion(env, data, 0, length, (jbyte *)buffer);
    (*env)->DeleteLocalRef(env, data);

    if ((*env)->ExceptionCheck(env))
    {
        (*env)->ExceptionDescribe(env);
        (*env)->ExceptionClear(env);
        free(buffer);
        free(newGamePath);
        free(newBaseDir);
        qspSetError(QSP_ERR_CANTLOADFILE);
        return;
    }

    if (!QSPLoadGameWorldFromData(buffer, (int)length, isAddLocs))
    {
        ADAPTER_LOGE("QSPLoadGameWorldFromData failed for an engine file request");
    }
    else if (!isAddLocs && newGamePath && newBaseDir)
    {
        adapterCallChangeQuestPath(newBaseDir);
        free(g_gamePath);
        free(g_baseDir);
        g_gamePath = newGamePath;
        g_baseDir = newBaseDir;
        newGamePath = NULL;
        newBaseDir = NULL;
    }

    free(buffer);
    free(newGamePath);
    free(newBaseDir);
}

/* ------------------------------------------------------------------------- */
/* Init / deinit                                                             */
/* ------------------------------------------------------------------------- */

static void adapterDeleteGlobalRefs(JNIEnv *env)
{
    if (g_callbacks) { (*env)->DeleteGlobalRef(env, g_callbacks); g_callbacks = NULL; }
    if (g_callbacksClass) { (*env)->DeleteGlobalRef(env, g_callbacksClass); g_callbacksClass = NULL; }
    if (g_actionClass) { (*env)->DeleteGlobalRef(env, g_actionClass); g_actionClass = NULL; }
    if (g_objectClass) { (*env)->DeleteGlobalRef(env, g_objectClass); g_objectClass = NULL; }
    if (g_errorClass) { (*env)->DeleteGlobalRef(env, g_errorClass); g_errorClass = NULL; }
    if (g_varsClass) { (*env)->DeleteGlobalRef(env, g_varsClass); g_varsClass = NULL; }
}

static jclass adapterFindClass(JNIEnv *env, const char *name)
{
    jclass local = (*env)->FindClass(env, name);
    jclass global;

    if (!local) return NULL;
    global = (jclass)(*env)->NewGlobalRef(env, local);
    (*env)->DeleteLocalRef(env, local);
    return global;
}

static int adapterInitDto(JNIEnv *env)
{
    g_actionClass = adapterFindClass(env, "com/questwave/player/dto/libQP/ActionData");
    if (!g_actionClass) return 0;
    g_actionName = (*env)->GetFieldID(env, g_actionClass, "name", "Ljava/lang/String;");
    g_actionImage = (*env)->GetFieldID(env, g_actionClass, "image", "Ljava/lang/String;");

    g_objectClass = adapterFindClass(env, "com/questwave/player/dto/libQP/ObjectData");
    if (!g_objectClass) return 0;
    g_objectName = (*env)->GetFieldID(env, g_objectClass, "name", "Ljava/lang/String;");
    g_objectImage = (*env)->GetFieldID(env, g_objectClass, "image", "Ljava/lang/String;");

    g_errorClass = adapterFindClass(env, "com/questwave/player/dto/libQP/ErrorData");
    if (!g_errorClass) return 0;
    g_errorLocName = (*env)->GetFieldID(env, g_errorClass, "locName", "Ljava/lang/String;");
    g_errorErrorNum = (*env)->GetFieldID(env, g_errorClass, "errorNum", "I");
    g_errorIndex = (*env)->GetFieldID(env, g_errorClass, "index", "I");
    g_errorLine = (*env)->GetFieldID(env, g_errorClass, "line", "I");

    g_varsClass = adapterFindClass(env, "com/questwave/player/dto/libQP/GetVarValuesResponse");
    if (!g_varsClass) return 0;
    g_varsSuccess = (*env)->GetFieldID(env, g_varsClass, "isSuccess", "Z");
    g_varsStringValue = (*env)->GetFieldID(env, g_varsClass, "stringValue", "Ljava/lang/String;");
    g_varsIntValue = (*env)->GetFieldID(env, g_varsClass, "intValue", "I");

    return g_actionName && g_actionImage && g_objectName && g_objectImage &&
           g_errorLocName && g_errorErrorNum && g_errorIndex && g_errorLine &&
           g_varsSuccess && g_varsStringValue && g_varsIntValue;
}

static int adapterCacheCallbacks(JNIEnv *env)
{
    g_mRefreshInt = (*env)->GetMethodID(env, g_callbacksClass, "RefreshInt", "()V");
    g_mShowPicture = (*env)->GetMethodID(env, g_callbacksClass, "ShowPicture", "(Ljava/lang/String;)V");
    g_mSetTimer = (*env)->GetMethodID(env, g_callbacksClass, "SetTimer", "(I)V");
    g_mShowMessage = (*env)->GetMethodID(env, g_callbacksClass, "ShowMessage", "(Ljava/lang/String;)V");
    g_mPlayFile = (*env)->GetMethodID(env, g_callbacksClass, "PlayFile", "(Ljava/lang/String;I)V");
    g_mIsPlayingFile = (*env)->GetMethodID(env, g_callbacksClass, "IsPlayingFile", "(Ljava/lang/String;)Z");
    g_mCloseFile = (*env)->GetMethodID(env, g_callbacksClass, "CloseFile", "(Ljava/lang/String;)V");
    g_mOpenGame = (*env)->GetMethodID(env, g_callbacksClass, "OpenGame", "(Ljava/lang/String;)V");
    g_mSaveGame = (*env)->GetMethodID(env, g_callbacksClass, "SaveGame", "(Ljava/lang/String;)V");
    g_mInputBox = (*env)->GetMethodID(env, g_callbacksClass, "InputBox", "(Ljava/lang/String;)Ljava/lang/String;");
    g_mGetMSCount = (*env)->GetMethodID(env, g_callbacksClass, "GetMSCount", "()I");
    g_mAddMenuItem = (*env)->GetMethodID(env, g_callbacksClass, "AddMenuItem", "(Ljava/lang/String;Ljava/lang/String;)V");
    g_mShowMenu = (*env)->GetMethodID(env, g_callbacksClass, "ShowMenu", "()V");
    g_mDeleteMenu = (*env)->GetMethodID(env, g_callbacksClass, "DeleteMenu", "()V");
    g_mWait = (*env)->GetMethodID(env, g_callbacksClass, "Wait", "(I)V");
    g_mShowWindow = (*env)->GetMethodID(env, g_callbacksClass, "ShowWindow", "(IZ)V");
    g_mGetFileContents = (*env)->GetMethodID(env, g_callbacksClass, "GetFileContents", "(Ljava/lang/String;)[B");
    g_mChangeQuestPath = (*env)->GetMethodID(env, g_callbacksClass, "ChangeQuestPath", "(Ljava/lang/String;)V");
    g_mCallbackException = (*env)->GetMethodID(env, g_callbacksClass, "OnCallbackException", "(Ljava/lang/Throwable;)V");
    if (!g_mCallbackException && (*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);

    return g_mRefreshInt && g_mShowPicture && g_mSetTimer && g_mShowMessage &&
           g_mPlayFile && g_mIsPlayingFile && g_mCloseFile && g_mOpenGame &&
           g_mSaveGame && g_mInputBox && g_mGetMSCount && g_mAddMenuItem &&
           g_mShowMenu && g_mDeleteMenu && g_mWait && g_mShowWindow &&
           g_mGetFileContents && g_mChangeQuestPath;
}

/* ------------------------------------------------------------------------- */
/* JNI: lifecycle                                                            */
/* ------------------------------------------------------------------------- */

JNIEXPORT jboolean JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPInit(JNIEnv *env, jobject thiz)
{
    jclass nativeClass = (*env)->GetObjectClass(env, thiz);
    jfieldID callbacksField = (*env)->GetFieldID(
        env, nativeClass, "callbacks",
        "Lcom/questwave/player/model/libQP/LibQpCallbacks;");
    jobject callbacks;

    if (!callbacksField)
    {
        ADAPTER_LOGE("LibQpCallbacks field not found");
        return JNI_FALSE;
    }

    callbacks = (*env)->GetObjectField(env, thiz, callbacksField);
    if (!callbacks)
    {
        ADAPTER_LOGE("LibQpCallbacks instance is null");
        return JNI_FALSE;
    }

    if ((*env)->GetJavaVM(env, &g_vm) != JNI_OK) g_vm = NULL;

    g_callbacks = (*env)->NewGlobalRef(env, callbacks);
    g_callbacksClass = (jclass)(*env)->NewGlobalRef(env, (*env)->GetObjectClass(env, callbacks));

    if (!g_callbacks || !g_callbacksClass ||
        !adapterCacheCallbacks(env) || !adapterInitDto(env) ||
        ((*env)->ExceptionCheck(env)))
    {
        ADAPTER_LOGE("Cannot cache Java callback methods/classes");
        if ((*env)->ExceptionCheck(env))
        {
            (*env)->ExceptionDescribe(env);
            (*env)->ExceptionClear(env);
        }
        adapterDeleteGlobalRefs(env);
        (*env)->DeleteLocalRef(env, callbacks);
        (*env)->DeleteLocalRef(env, nativeClass);
        return JNI_FALSE;
    }

    (*env)->DeleteLocalRef(env, callbacks);
    (*env)->DeleteLocalRef(env, nativeClass);

    g_pendingMenuIndex = -1;

    QSPInit();

    QSPSetCallBack(QSP_CALL_REFRESHINT, (QSP_CALLBACK)adapterCallRefresh);
    QSPSetCallBack(QSP_CALL_SHOWIMAGE, (QSP_CALLBACK)adapterCallShowPicture);
    QSPSetCallBack(QSP_CALL_SHOWMSGSTR, (QSP_CALLBACK)adapterCallShowMessage);
    QSPSetCallBack(QSP_CALL_SETTIMER, (QSP_CALLBACK)adapterCallSetTimer);
    QSPSetCallBack(QSP_CALL_PLAYFILE, (QSP_CALLBACK)adapterCallPlayFile);
    QSPSetCallBack(QSP_CALL_ISPLAYINGFILE, (QSP_CALLBACK)adapterCallIsPlayingFile);
    QSPSetCallBack(QSP_CALL_CLOSEFILE, (QSP_CALLBACK)adapterCallCloseFile);
    QSPSetCallBack(QSP_CALL_OPENGAMESTATUS, (QSP_CALLBACK)adapterCallOpenGameStatus);
    QSPSetCallBack(QSP_CALL_SAVEGAMESTATUS, (QSP_CALLBACK)adapterCallSaveGameStatus);
    QSPSetCallBack(QSP_CALL_INPUTBOX, (QSP_CALLBACK)adapterCallInputBox);
    QSPSetCallBack(QSP_CALL_GETMSCOUNT, (QSP_CALLBACK)adapterCallGetMSCount);
    QSPSetCallBack(QSP_CALL_SHOWMENU, (QSP_CALLBACK)adapterCallShowMenu);
    QSPSetCallBack(QSP_CALL_SHOWWINDOW, (QSP_CALLBACK)adapterCallShowWindow);
    QSPSetCallBack(QSP_CALL_SLEEP, (QSP_CALLBACK)adapterCallSleep);
    QSPSetCallBack(QSP_CALL_OPENGAME, (QSP_CALLBACK)adapterLoadGameFile);

    ADAPTER_LOGI("QSP 5.7.0 initialized");
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPDeInit(JNIEnv *env, jobject thiz)
{
    (void)thiz;
    QSPTerminate();

    if (g_gamePath) { free(g_gamePath); g_gamePath = NULL; }
    if (g_baseDir) { free(g_baseDir); g_baseDir = NULL; }

    adapterDeleteGlobalRefs(env);
    g_vm = NULL;
}

/* ------------------------------------------------------------------------- */
/* JNI: engine information                                                   */
/* ------------------------------------------------------------------------- */

JNIEXPORT jboolean JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPIsInCallBack(JNIEnv *env, jobject thiz)
{
    (void)env; (void)thiz;
    return QSPIsInCallBack() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPEnableDebugMode(JNIEnv *env, jobject thiz, jboolean isDebug)
{
    (void)env; (void)thiz;
    QSPEnableDebugMode(isDebug == JNI_TRUE ? QSP_TRUE : QSP_FALSE);
}

JNIEXPORT jobject JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPGetCurStateData(JNIEnv *env, jobject thiz)
{
    (void)env; (void)thiz;
    return NULL; /* unused by Questwave */
}

JNIEXPORT jstring JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPGetVersion(JNIEnv *env, jobject thiz)
{
    (void)thiz;
    return adapterNewString(env, QSPGetVersion());
}

JNIEXPORT jstring JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPGetCompiledDateTime(JNIEnv *env, jobject thiz)
{
    (void)thiz;
    return adapterNewString(env, QSPGetCompiledDateTime());
}

JNIEXPORT jint JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPGetFullRefreshCount(JNIEnv *env, jobject thiz)
{
    (void)env; (void)thiz;
    return (jint)QSPGetFullRefreshCount();
}

JNIEXPORT jstring JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPGetQstFullPath(JNIEnv *env, jobject thiz)
{
    (void)thiz;
    return adapterNewString(env, g_gamePath);
}

JNIEXPORT jstring JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPGetCurLoc(JNIEnv *env, jobject thiz)
{
    (void)thiz;
    return adapterNewString(env, QSPGetCurLoc());
}

JNIEXPORT jobject JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPGetExprValue(JNIEnv *env, jobject thiz)
{
    (void)env; (void)thiz;
    return NULL; /* unused by Questwave */
}

/* ------------------------------------------------------------------------- */
/* JNI: texts                                                                */
/* ------------------------------------------------------------------------- */

JNIEXPORT jstring JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPGetMainDesc(JNIEnv *env, jobject thiz)
{
    (void)thiz;
    return adapterNewString(env, QSPGetMainDesc());
}

JNIEXPORT jboolean JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPIsMainDescChanged(JNIEnv *env, jobject thiz)
{
    (void)env; (void)thiz;
    return QSPIsMainDescChanged() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPGetVarsDesc(JNIEnv *env, jobject thiz)
{
    (void)thiz;
    return adapterNewString(env, QSPGetVarsDesc());
}

JNIEXPORT jboolean JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPIsVarsDescChanged(JNIEnv *env, jobject thiz)
{
    (void)env; (void)thiz;
    return QSPIsVarsDescChanged() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jobject JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPGetVarValuesCount(JNIEnv *env, jobject thiz, jstring name)
{
    /* Questwave does not call it; the QSP 5.9.5 adapter returns null too. */
    (void)env; (void)thiz; (void)name;
    return NULL;
}

JNIEXPORT jobject JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPGetVarValues(JNIEnv *env, jobject thiz,
                                                                           jstring name, jint ind)
{
    QSP_CHAR *nameBuffer;
    QSP_CHAR *stringPtr = NULL;
    int numValue = 0;
    QSP_BOOL success;
    jobject result;
    jstring stringValue;

    (void)thiz;
    if (!env || !g_varsClass) return NULL;

    nameBuffer = adapterCopyJavaString(env, name);
    if (!nameBuffer) return NULL;
    success = QSPGetVarValues(nameBuffer, (int)ind, &numValue, &stringPtr);
    free(nameBuffer);

    result = (*env)->AllocObject(env, g_varsClass);
    if (!result) return NULL;

    (*env)->SetBooleanField(env, result, g_varsSuccess, success ? JNI_TRUE : JNI_FALSE);
    if (success)
    {
        stringValue = adapterNewString(env, stringPtr);
        if (adapterJniFailed(env))
        {
            (*env)->DeleteLocalRef(env, result);
            return NULL;
        }
        (*env)->SetObjectField(env, result, g_varsStringValue, stringValue);
        (*env)->DeleteLocalRef(env, stringValue);
        (*env)->SetIntField(env, result, g_varsIntValue, (jint)numValue);
    }
    return result;
}

JNIEXPORT jint JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPGetMaxVarsCount(JNIEnv *env, jobject thiz)
{
    (void)env; (void)thiz;
    return (jint)QSPGetMaxVarsCount();
}

JNIEXPORT jobject JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPGetVarNameByIndex(JNIEnv *env, jobject thiz, jint index)
{
    (void)env; (void)thiz; (void)index;
    return NULL; /* unused by Questwave */
}

JNIEXPORT void JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPSetInputStrText(JNIEnv *env, jobject thiz, jstring val)
{
    QSP_CHAR *buffer;

    (void)thiz;
    buffer = adapterCopyJavaString(env, val);
    QSPSetInputStrText(buffer ? buffer : (const QSP_CHAR *)u"");
    free(buffer);
}

/* ------------------------------------------------------------------------- */
/* JNI: actions                                                              */
/* ------------------------------------------------------------------------- */

JNIEXPORT jint JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPGetActionsCount(JNIEnv *env, jobject thiz)
{
    (void)env; (void)thiz;
    return (jint)QSPGetActions(NULL, 0);
}

JNIEXPORT jobject JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPGetActionData(JNIEnv *env, jobject thiz, jint ind)
{
    QSPListItem items[LEGACY_MAX_ACTIONS];
    int count;
    jobject result;
    jstring name;
    jstring image;

    (void)thiz;
    if (!env || !g_actionClass) return NULL;

    count = QSPGetActions(items, LEGACY_MAX_ACTIONS);
    if (ind < 0 || ind >= count)
        return NULL;

    result = (*env)->AllocObject(env, g_actionClass);
    if (!result) return NULL;

    name = adapterNewString(env, items[ind].Name);
    image = adapterNewPathString(env, items[ind].Image, 0);
    if (adapterJniFailed(env))
    {
        if (name) (*env)->DeleteLocalRef(env, name);
        if (image) (*env)->DeleteLocalRef(env, image);
        (*env)->DeleteLocalRef(env, result);
        return NULL;
    }
    (*env)->SetObjectField(env, result, g_actionName, name);
    (*env)->SetObjectField(env, result, g_actionImage, image);
    (*env)->DeleteLocalRef(env, name);
    (*env)->DeleteLocalRef(env, image);
    return result;
}

JNIEXPORT jboolean JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPExecuteSelActionCode(JNIEnv *env, jobject thiz, jboolean isRefresh)
{
    (void)env; (void)thiz;
    return QSPExecuteSelActionCode(isRefresh == JNI_TRUE ? QSP_TRUE : QSP_FALSE) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPSetSelActionIndex(JNIEnv *env, jobject thiz,
                                                                                jint ind, jboolean isRefresh)
{
    (void)env; (void)thiz;
    return QSPSetSelActionIndex((int)ind, isRefresh == JNI_TRUE ? QSP_TRUE : QSP_FALSE) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPGetSelActionIndex(JNIEnv *env, jobject thiz)
{
    (void)env; (void)thiz;
    return (jint)QSPGetSelActionIndex();
}

JNIEXPORT jboolean JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPIsActionsChanged(JNIEnv *env, jobject thiz)
{
    (void)env; (void)thiz;
    return QSPIsActionsChanged() ? JNI_TRUE : JNI_FALSE;
}

/* ------------------------------------------------------------------------- */
/* JNI: objects                                                              */
/* ------------------------------------------------------------------------- */

JNIEXPORT jint JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPGetObjectsCount(JNIEnv *env, jobject thiz)
{
    (void)env; (void)thiz;
    return (jint)QSPGetObjects(NULL, 0);
}

JNIEXPORT jobject JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPGetObjectData(JNIEnv *env, jobject thiz, jint ind)
{
    QSPListItem *items;
    int count;
    jobject result = NULL;
    jstring name;
    jstring image;

    (void)thiz;
    if (!env || !g_objectClass) return NULL;

    items = (QSPListItem *)malloc(sizeof(QSPListItem) * LEGACY_MAX_OBJECTS);
    if (!items) return NULL;

    count = QSPGetObjects(items, LEGACY_MAX_OBJECTS);
    if (ind >= 0 && ind < count)
    {
        result = (*env)->AllocObject(env, g_objectClass);
        if (result)
        {
            name = adapterNewString(env, items[ind].Name);
            image = adapterNewPathString(env, items[ind].Image, 0);
            if (adapterJniFailed(env))
            {
                if (name) (*env)->DeleteLocalRef(env, name);
                if (image) (*env)->DeleteLocalRef(env, image);
                (*env)->DeleteLocalRef(env, result);
                result = NULL;
            }
            else
            {
                (*env)->SetObjectField(env, result, g_objectName, name);
                (*env)->SetObjectField(env, result, g_objectImage, image);
                (*env)->DeleteLocalRef(env, name);
                (*env)->DeleteLocalRef(env, image);
            }
        }
    }
    free(items);
    return result;
}

JNIEXPORT jboolean JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPSetSelObjectIndex(JNIEnv *env, jobject thiz,
                                                                                jint ind, jboolean isRefresh)
{
    (void)env; (void)thiz;
    return QSPSetSelObjectIndex((int)ind, isRefresh == JNI_TRUE ? QSP_TRUE : QSP_FALSE) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPGetSelObjectIndex(JNIEnv *env, jobject thiz)
{
    (void)env; (void)thiz;
    return (jint)QSPGetSelObjectIndex();
}

JNIEXPORT jboolean JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPIsObjectsChanged(JNIEnv *env, jobject thiz)
{
    (void)env; (void)thiz;
    return QSPIsObjectsChanged() ? JNI_TRUE : JNI_FALSE;
}

/* ------------------------------------------------------------------------- */
/* JNI: code execution                                                       */
/* ------------------------------------------------------------------------- */

JNIEXPORT jboolean JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPExecString(JNIEnv *env, jobject thiz,
                                                                        jstring s, jboolean isRefresh)
{
    QSP_CHAR *buffer;
    QSP_BOOL result;

    (void)thiz;
    buffer = adapterCopyJavaString(env, s);
    result = QSPExecString(buffer ? buffer : (const QSP_CHAR *)u"",
                           isRefresh == JNI_TRUE ? QSP_TRUE : QSP_FALSE);
    free(buffer);
    return result ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPExecLocationCode(JNIEnv *env, jobject thiz,
                                                                               jstring name, jboolean isRefresh)
{
    QSP_CHAR *buffer;
    QSP_BOOL result;

    (void)thiz;
    buffer = adapterCopyJavaString(env, name);
    result = QSPExecLocationCode(buffer ? buffer : (const QSP_CHAR *)u"",
                                 isRefresh == JNI_TRUE ? QSP_TRUE : QSP_FALSE);
    free(buffer);
    return result ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPExecCounter(JNIEnv *env, jobject thiz, jboolean isRefresh)
{
    (void)env; (void)thiz;
    return QSPExecCounter(isRefresh == JNI_TRUE ? QSP_TRUE : QSP_FALSE) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPExecUserInput(JNIEnv *env, jobject thiz, jboolean isRefresh)
{
    (void)env; (void)thiz;
    return QSPExecUserInput(isRefresh == JNI_TRUE ? QSP_TRUE : QSP_FALSE) ? JNI_TRUE : JNI_FALSE;
}

/* ------------------------------------------------------------------------- */
/* JNI: errors                                                               */
/* ------------------------------------------------------------------------- */

JNIEXPORT jobject JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPGetLastErrorData(JNIEnv *env, jobject thiz)
{
    QSPErrorInfo info;
    jobject result;
    jstring location;

    (void)thiz;
    if (!env || !g_errorClass) return NULL;

    info = QSPGetLastErrorData();
    result = (*env)->AllocObject(env, g_errorClass);
    if (!result) return NULL;

    location = adapterNewString(env, info.LocName);
    if (adapterJniFailed(env))
    {
        if (location) (*env)->DeleteLocalRef(env, location);
        (*env)->DeleteLocalRef(env, result);
        return NULL;
    }
    (*env)->SetObjectField(env, result, g_errorLocName, location);
    (*env)->DeleteLocalRef(env, location);
    (*env)->SetIntField(env, result, g_errorErrorNum, (jint)info.ErrorNum);
    (*env)->SetIntField(env, result, g_errorIndex, (jint)info.ActIndex);
    (*env)->SetIntField(env, result, g_errorLine, (jint)info.IntLineNum);
    return result;
}

JNIEXPORT jstring JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPGetErrorDesc(JNIEnv *env, jobject thiz, jint errorNum)
{
    (void)thiz;
    return adapterNewString(env, QSPGetErrorDesc((int)errorNum));
}

/* ------------------------------------------------------------------------- */
/* JNI: game management                                                      */
/* ------------------------------------------------------------------------- */

JNIEXPORT jboolean JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPLoadGameWorldFromData(JNIEnv *env, jobject thiz,
                                                                                    jbyteArray data, jint dataSize,
                                                                                    jstring fileName)
{
    jbyte *buffer;
    QSP_BOOL result;

    (void)thiz;
    if (!env || !data || dataSize < 0) return JNI_FALSE;
    /* dataSize comes from Java; never read more than the array holds */
    if ((*env)->GetArrayLength(env, data) < dataSize) return JNI_FALSE;

    buffer = (jbyte *)malloc((size_t)dataSize + 1);
    if (!buffer) return JNI_FALSE;
    (*env)->GetByteArrayRegion(env, data, 0, dataSize, buffer);
    if (adapterJniFailed(env))
    {
        free(buffer);
        return JNI_FALSE;
    }

    /* Remember the game location for INCLUDE / OPENQST requests. */
    if (g_gamePath) { free(g_gamePath); g_gamePath = NULL; }
    if (g_baseDir) { free(g_baseDir); g_baseDir = NULL; }

    if (fileName)
    {
        g_gamePath = adapterCopyJavaString(env, fileName);
        if (g_gamePath) g_baseDir = adapterDirName(g_gamePath);
    }

    /* The world is replaced; the call is made from Java's QSP thread. */
    result = QSPLoadGameWorldFromData((const char *)buffer, (int)dataSize, QSP_FALSE)
             ? JNI_TRUE : JNI_FALSE;

    /* Tell Java which directory the quest was loaded from. This also keeps
     * image/audio lookup inside the actual game folder. */
    if (result && g_baseDir && g_baseDir[0])
        adapterCallChangeQuestPath(g_baseDir);

    free(buffer);
    return result;
}

/* A save is the engine's UTF-16 text. It is written exactly like
 * QSPSaveGameAsFile() writes it (no terminating NUL), so a save is the same
 * file whichever way it was made. The engine function is used directly:
 * ONGSAVE runs inside every save call, and the public QSPSaveGameAsData()
 * would run it a second time to measure a too small buffer. */
JNIEXPORT jbyteArray JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPSaveGameAsData(JNIEnv *env, jobject thiz,
                                                                             jboolean isRefresh)
{
    QSP_CHAR *data = NULL;
    int length;
    jbyteArray result;

    (void)thiz;
    if (qspIsExitOnError && qspErrorNum) return NULL;
    qspPrepareExecution();
    if (qspIsDisableCodeExec) return NULL;

    length = qspSaveGameStatusToString(&data);
    if (qspErrorNum || length <= 0 || !data)
    {
        free(data);
        return NULL;
    }

    /* A Java array is limited to INT_MAX bytes; a larger state cannot be returned. */
    if ((size_t)length > (size_t)INT_MAX / sizeof(QSP_CHAR))
    {
        free(data);
        return NULL;
    }

    result = (*env)->NewByteArray(env, (jsize)((size_t)length * sizeof(QSP_CHAR)));
    if (result)
        (*env)->SetByteArrayRegion(env, result, 0,
                                   (jsize)((size_t)length * sizeof(QSP_CHAR)), (const jbyte *)data);
    free(data);

    if (result && isRefresh == JNI_TRUE) qspCallRefreshInt(QSP_FALSE);
    return result;
}

JNIEXPORT jboolean JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPOpenSavedGameFromData(JNIEnv *env, jobject thiz,
                                                                                   jbyteArray data, jint dataSize,
                                                                                   jboolean isRefresh)
{
    QSP_CHAR *buffer;
    size_t units;
    QSP_BOOL result;

    (void)thiz;
    if (!env || !data || dataSize <= 0) return JNI_FALSE;
    /* dataSize comes from Java; never read more than the array holds */
    if ((*env)->GetArrayLength(env, data) < dataSize) return JNI_FALSE;
    /* A 5.7.0 save is whole 16-bit characters; anything else is another format
     * (for example a save of the 5.9.5 engine) or a damaged file. The engine
     * reports it as an unreadable file. */
    if ((size_t)dataSize % sizeof(QSP_CHAR) != 0)
    {
        qspSetError(QSP_ERR_CANTLOADFILE);
        return JNI_FALSE;
    }

    units = (size_t)dataSize / sizeof(QSP_CHAR);
    buffer = (QSP_CHAR *)malloc((units + 1) * sizeof(QSP_CHAR));
    if (!buffer) return JNI_FALSE;
    (*env)->GetByteArrayRegion(env, data, 0, dataSize, (jbyte *)buffer);
    if (adapterJniFailed(env))
    {
        free(buffer);
        return JNI_FALSE;
    }
    buffer[units] = 0;

    result = QSPOpenSavedGameFromData(buffer, isRefresh == JNI_TRUE ? QSP_TRUE : QSP_FALSE)
             ? JNI_TRUE : JNI_FALSE;

    free(buffer);
    return result;
}

JNIEXPORT jboolean JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPRestartGame(JNIEnv *env, jobject thiz, jboolean isRefresh)
{
    (void)env; (void)thiz;
    return QSPRestartGame(isRefresh == JNI_TRUE ? QSP_TRUE : QSP_FALSE) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_questwave_player_model_libQP_NativeMethodsLegacy_QSPSelectMenuItem(JNIEnv *env, jobject thiz, jint index)
{
    (void)env; (void)thiz;
    g_pendingMenuIndex = (int)index;
}
