package com.wangzan101.vexia_zovex.core.cap.sandbox

/**
 * Runtime里装的Package,Large致几类:Python 与 Node Runtime(连同 pip", "npm 等打PackageTools);处理文档和Images的Package
 * (SkillsScript清单里 `apk:` 需要的都在这里,如 PDF 取字用的 py3-pypdf,另有 poppler-utils", "py3-pillow 和Chinese字体);
 * 常用Command lineTools(curl", "zip", "git", "jq 等);以及跟随PhoneTime zone所需的 tzdata。清单就是Down面这份,注释不逐个列。
 * 都在 Alpine 3.22 的 main/community 里,构建时装进自带的Runtime
 * (tools/sandbox/build-runtime.py 的 WANT 与此一致,BundledRuntimeTest 核对)。
 */
val SANDBOX_PACKAGES: List<String> = listOf(
    "python3", "nodejs", "npm", "py3-pillow", "py3-pypdf", "tzdata",
    "py3-pip", "py3-setuptools", "py3-wheel", "py3-packaging",
    "poppler-utils", "font-wqy-zenhei", "fontconfig",
    "curl", "unzip", "zip", "git", "jq",
)
