#!/usr/bin/env python3
"""AstraItems 离线构建：使用本机真实服务端 API / 插件 jar 编译，内嵌 SQLite 与 MySQL 驱动。

- 目标 Java 21（javac --release 21），可在 Java 25 运行时上运行。
- 不联网、不使用 Maven/Gradle。
- 运行纯逻辑离线测试，失败则中止。
"""
from pathlib import Path
import subprocess
import sys
import zipfile

ROOT = Path(__file__).resolve().parent
SERVER = ROOT.parent / "astraworld-server"
LIBS = SERVER / "libraries"
API = LIBS / "fun/bm/lecithin/lecithin-api/26.3.build.120-alpha/lecithin-api-26.3.build.120-alpha.jar"
MM = SERVER / "plugins/mm怪物与技能引擎.jar"
LEGEND = SERVER / "plugins/LegendCore-1.1.9.1--SHOT.jar"
PAPI = SERVER / "plugins/PlaceholderAPI-2.12.3.jar"
SQLITE = LIBS / "org/xerial/sqlite-jdbc/3.49.1.0/sqlite-jdbc-3.49.1.0.jar"
MYSQL = LIBS / "com/mysql/mysql-connector-j/9.2.0/mysql-connector-j-9.2.0.jar"

COMPILE_JARS = [API, MM, LEGEND, PAPI] + sorted(LIBS.rglob("*.jar"))
SHADED = [SQLITE, MYSQL]
SKIP_PREFIXES = ("META-INF/versions/",)
SKIP_EXACT = {"module-info.class", "META-INF/MANIFEST.MF", "META-INF/INDEX.LIST",
              "META-INF/DEPENDENCIES", "META-INF/LICENSE", "META-INF/NOTICE", "META-INF/LICENSE.txt",
              "META-INF/NOTICE.txt", "META-INF/ASL2.0"}


def run(cmd: list) -> None:
    """执行命令；失败时只回显输出尾部，避免超长 classpath 淹没日志。"""
    result = subprocess.run(cmd, capture_output=True, text=True)
    tail = "\n".join((result.stdout + result.stderr).splitlines()[-25:])
    if result.returncode != 0:
        print(tail, file=sys.stderr)
        raise SystemExit("命令失败: " + " ".join(cmd[:3]))
    if tail.strip():
        print(tail)


def main() -> int:
    for jar in COMPILE_JARS + SHADED:
        if not jar.exists():
            print(f"缺少依赖: {jar}", file=sys.stderr)
            return 1

    build = ROOT / "build"
    classes = build / "classes"
    tests = build / "test-classes"
    for directory in (classes, tests):
        directory.mkdir(parents=True, exist_ok=True)
        for old in directory.rglob("*"):
            if old.is_file():
                old.unlink()

    sources = sorted((ROOT / "src/main/java").rglob("*.java"))
    classpath = ":".join(str(j) for j in COMPILE_JARS)
    print(f"编译 {len(sources)} 个源文件 -> {classes}")
    run(["javac", "--release", "21", "-encoding", "UTF-8", "-nowarn",
         "-cp", classpath, "-d", str(classes), *map(str, sources)])

    test_sources = sorted((ROOT / "src/test/java").rglob("*.java"))
    print(f"编译 {len(test_sources)} 个测试文件 -> {tests}")
    run(["javac", "--release", "21", "-encoding", "UTF-8", "-nowarn",
         "-cp", str(classes) + ":" + classpath, "-d", str(tests),
         *map(str, test_sources)])

    print("运行离线测试")
    run(["java", "-Dait.root=" + str(ROOT), "-cp", str(classes) + ":" + str(tests) + ":" + classpath,
         "dev.astra.items.OfflineTests"])

    out = build / "AstraItems-1.0.0.jar"
    services = {}
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as jar:
        for path in classes.rglob("*.class"):
            jar.write(path, path.relative_to(classes))
        resources = ROOT / "src/main/resources"
        for path in resources.rglob("*"):
            if path.is_file():
                jar.write(path, path.relative_to(resources))
        for dependency in SHADED:
            with zipfile.ZipFile(dependency) as source:
                for info in source.infolist():
                    name = info.filename
                    if info.is_dir() or name in SKIP_EXACT or name.startswith(SKIP_PREFIXES):
                        continue
                    if name.startswith("META-INF/") and name.endswith((".SF", ".RSA", ".DSA", ".EC")):
                        continue
                    if name.startswith("META-INF/services/"):
                        services.setdefault(name, []).extend(
                            line.strip() for line in source.read(info).decode("utf-8", "replace").splitlines()
                            if line.strip() and not line.strip().startswith("#"))
                        continue
                    jar.writestr(name, source.read(info))
        for name, lines in services.items():
            unique = sorted(set(lines))
            jar.writestr(name, "\n".join(unique) + "\n")

    size_mb = out.stat().st_size / (1024 * 1024)
    print(f"产物: {out} ({size_mb:.1f} MB)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
