package com.questwave.player.model.libQP;

/**
 * The surface of a QSP engine as the player uses it. Each engine is a separate native
 * library with its own JNI class: {@link NativeMethods} (QSP 5.9.5, the default) and
 * {@link NativeMethodsLegacy} (QSP 5.7.0). They have different JNI symbols, so both
 * libraries can be loaded in one process, and only one of them runs at a time.
 */
public interface QspNative {
    /** @return false if the engine could not be set up (the reason is in the system log) */
    boolean QSPInit();
    void QSPDeInit();
    boolean QSPIsInCallBack();
    void QSPEnableDebugMode(boolean isDebug);
    Object QSPGetCurStateData();
    String QSPGetVersion();
    String QSPGetCompiledDateTime();
    int QSPGetFullRefreshCount();
    String QSPGetQstFullPath();
    String QSPGetCurLoc();
    Object QSPGetExprValue();
    String QSPGetMainDesc();
    boolean QSPIsMainDescChanged();
    String QSPGetVarsDesc();
    boolean QSPIsVarsDescChanged();
    Object QSPGetVarValuesCount(String name);
    Object QSPGetVarValues(String name, int ind);
    int QSPGetMaxVarsCount();
    Object QSPGetVarNameByIndex(int index);
    void QSPSetInputStrText(String val);
    int QSPGetActionsCount();
    Object QSPGetActionData(int ind);
    boolean QSPExecuteSelActionCode(boolean isRefresh);
    boolean QSPSetSelActionIndex(int ind, boolean isRefresh);
    int QSPGetSelActionIndex();
    boolean QSPIsActionsChanged();
    Object QSPGetObjectData(int ind);
    int QSPGetObjectsCount();
    boolean QSPSetSelObjectIndex(int ind, boolean isRefresh);
    int QSPGetSelObjectIndex();
    boolean QSPIsObjectsChanged();
    boolean QSPExecString(String s, boolean isRefresh);
    boolean QSPExecLocationCode(String name, boolean isRefresh);
    boolean QSPExecCounter(boolean isRefresh);
    boolean QSPExecUserInput(boolean isRefresh);
    Object QSPGetLastErrorData();
    String QSPGetErrorDesc(int errorNum);
    boolean QSPLoadGameWorldFromData(byte[] data , int dataSize, String fileName);
    byte[] QSPSaveGameAsData(boolean isRefresh);
    boolean QSPOpenSavedGameFromData(byte[] data , int dataSize, boolean isRefresh);
    boolean QSPRestartGame(boolean isRefresh);
    void QSPSelectMenuItem(int index);
}
