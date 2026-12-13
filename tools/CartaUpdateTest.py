from pathlib import Path
import os, subprocess, tempfile, zipfile

root = Path(__file__).resolve().parents[1]
home = Path.home()
sdk = Path(os.environ.get("ANDROID_HOME", home / "AppData/Local/Android/sdk"))
gradle = Path(os.environ.get("GRADLE_USER_HOME", home / ".gradle")) / "caches/modules-2/files-2.1"
android = sdk / "platforms/android-36/android.jar"
core = next((gradle / "androidx.core/core/1.16.0").rglob("core-1.16.0.aar"))
jsonjar = next((gradle / "org.json/json/20231013").rglob("json-20231013.jar"))
with tempfile.TemporaryDirectory(prefix="cartascan-ota-test-") as work:
    work = Path(work)
    classes = work / "androidx-core.jar"
    with zipfile.ZipFile(core) as archive:
        classes.write_bytes(archive.read("classes.jar"))
    cp = os.pathsep.join(map(str, (jsonjar, android, classes)))
    main = root / "app/src/main/java/it/cartascan/app/CartaUpdate.java"
    test = root / "tools/CartaUpdateFixture.java"
    subprocess.run(["javac", "-encoding", "UTF-8", "-classpath", cp, "-d", str(work), str(main), str(test)], check=True)
    subprocess.run(["java", "-classpath", str(work)+os.pathsep+cp, "it.cartascan.app.CartaUpdateFixture"], check=True)
