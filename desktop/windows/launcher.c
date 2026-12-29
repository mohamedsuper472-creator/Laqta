/* Starts Laqta inside this program, so Windows shows it as "Laqta" and not as "Java". */
#include <windows.h>
#include <shellapi.h>
#include <stdio.h>
#include <jni.h>

typedef jint (JNICALL *Create)(JavaVM **, void **, void *);

static wchar_t home[MAX_PATH];
static int code = 1;


/* Java reads its options in the computer's own alphabet; short 8.3 names help where that cannot spell a folder. */
static char *local(const wchar_t *text) {
    BOOL lost = FALSE;
    wchar_t brief[MAX_PATH * 2];
    int size = WideCharToMultiByte(CP_ACP, 0, text, -1, NULL, 0, NULL, &lost);
    if (lost && GetShortPathNameW(text, brief, MAX_PATH * 2)) text = brief;
    size = WideCharToMultiByte(CP_ACP, 0, text, -1, NULL, 0, NULL, NULL);
    char *out = malloc(size);
    WideCharToMultiByte(CP_ACP, 0, text, -1, out, size, NULL, NULL);
    return out;
}

static DWORD fail(const wchar_t *what) {
    MessageBoxW(NULL, what, L"Laqta", MB_ICONERROR);
    return 1;
}

static DWORD WINAPI run(LPVOID unused) {
    wchar_t path[MAX_PATH * 2], data[MAX_PATH];
    swprintf(path, MAX_PATH * 2, L"%ls\\java\\bin", home);
    SetDllDirectoryW(path);
    swprintf(path, MAX_PATH * 2, L"%ls\\java\\bin\\server\\jvm.dll", home);
    HMODULE jvm = LoadLibraryExW(path, NULL, LOAD_WITH_ALTERED_SEARCH_PATH);
    if (!jvm) return fail(L"Some of Laqta's files are missing. Please install it again.");
    Create create = (Create) (void *) GetProcAddress(jvm, "JNI_CreateJavaVM");

    char *base = local(home), line[8][2048];
    if (!GetEnvironmentVariableW(L"LOCALAPPDATA", data, MAX_PATH)) wcscpy(data, home);
    wcscat(data, L"\\Laqta");
    CreateDirectoryW(data, NULL);
    char *own = local(data);
    snprintf(line[0], 2048, "-Djava.class.path=%s\\app\\laqta.jar;%s\\app\\gson.jar;%s\\app\\jna.jar;%s\\app\\jna-platform.jar", base, base, base, base);
    snprintf(line[1], 2048, "-Djna.boot.library.path=%s\\app", base);
    snprintf(line[2], 2048, "-Dlaqta.ffmpeg=%s\\ffmpeg", base);
    snprintf(line[3], 2048, "-XX:SharedArchiveFile=%s\\start.jsa", own);
    snprintf(line[4], 2048, "-XX:ErrorFile=%s\\crash.log", own);
    JavaVMOption options[] = {
        {line[0]}, {line[1]}, {line[2]}, {line[3]}, {line[4]},
        {"-XX:+AutoCreateSharedArchive"}, {"-Xshare:auto"}, {"-Xlog:disable"},
        /* Small and quiet: little memory, no extra threads for tidying up. */
        {"-Xms12m"}, {"-Xmx256m"}, {"-XX:+UseSerialGC"}, {"-XX:TieredStopAtLevel=1"}, {"-XX:MinHeapFreeRatio=10"}, {"-XX:MaxHeapFreeRatio=30"},
        {"-Djna.nounpack=true"}, {"-Dsun.java2d.d3d=false"}, {"-Dsun.awt.noerasebackground=true"}, {"-Dfile.encoding=UTF-8"},
    };
    JavaVMInitArgs args = {JNI_VERSION_10, sizeof options / sizeof *options, options, JNI_TRUE};
    JavaVM *vm;
    JNIEnv *env;
    if (create(&vm, (void **) &env, &args) != JNI_OK) return fail(L"Laqta could not start. Close some programs and try again.");

    jclass type = (*env)->FindClass(env, "dev/laqta/desktop/Main");
    jmethodID start = type ? (*env)->GetStaticMethodID(env, type, "main", "([Ljava/lang/String;)V") : NULL;
    if (!start) return fail(L"Some of Laqta's files are missing. Please install it again.");
    int count;
    wchar_t **words = CommandLineToArgvW(GetCommandLineW(), &count);
    jobjectArray given = (*env)->NewObjectArray(env, count - 1, (*env)->FindClass(env, "java/lang/String"), NULL);
    for (int i = 1; i < count; i++) (*env)->SetObjectArrayElement(env, given, i - 1, (*env)->NewString(env, (jchar *) words[i], (jsize) wcslen(words[i])));
    (*env)->CallStaticVoidMethod(env, type, start, given);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        return fail(L"Laqta could not start. The file laqta.log in %LOCALAPPDATA%\\Laqta says why.");
    }
    code = 0;
    (*vm)->DestroyJavaVM(vm);
    return 0;
}

int WINAPI wWinMain(HINSTANCE self, HINSTANCE before, PWSTR line, int show) {
    GetModuleFileNameW(NULL, home, MAX_PATH);
    *wcsrchr(home, L'\\') = 0;
    HANDLE thread = CreateThread(NULL, 4 << 20, run, NULL, STACK_SIZE_PARAM_IS_A_RESERVATION, NULL);
    WaitForSingleObject(thread, INFINITE);
    return code;
}
