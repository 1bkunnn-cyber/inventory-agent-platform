# V21 源码交付

在仓库根目录使用 Python 3.10+。本地联调执行以下 PowerShell 命令。

```powershell
python ops/package.py logs/delivery-v21 --worktree
if ($LASTEXITCODE) { throw "打包失败" }
$base = git rev-parse --short=12 HEAD
python ops/verify_release.py "logs/delivery-v21/flowmind-$base-worktree.zip"
```

本地包读取磁盘上清单内的文件，包括尚未提交的源码。基准提交只标识起点。打包期间请暂停编辑，逐文件读取无法保证跨文件原子快照。未列入清单的文件不会进入本地包。交付目录中之前成功生成的包可能仍在，命令失败时请停止使用该目录。

正式交付在干净检出中执行以下命令。首次交付需先提交整套 V21 文件。CI 还会解包执行容器验收。

```sh
set -eu
python3 ops/test_release.py
python3 ops/package.py release
python3 ops/verify_release.py release/*.zip --expected-commit "$(git rev-parse HEAD)"
```

收件人从可信检出取得 `ops/verify_release.py`，将 ZIP 和同名附加 `.sha256` 的文件放在一起，解压前执行最后一条校验命令。验证脚本只依赖标准库，提交参数也可直接填入预期的完整提交号。它核对外层摘要、精确路径、常规文件类型、解压大小、模式和包内 `FLOWMIND-MANIFEST.json` 逐文件 SHA-256。校验成功后按 [交付文档](delivery.md) 操作。

新增或删除交付文件时同步评审 `ops/verify_release.py` 中的 SOURCES。正式包使用 git archive，交付根目录中出现未审核文件会失败。清单不会检测源码内误写的密钥。哈希不提供签名，若有人能同时替换包和摘要，仍需依靠可信 CI 运行记录或另行核对可信摘要。
