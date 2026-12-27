# Builds Manzil Studio: runs the tests, makes the program with PyInstaller, then the installer with Inno Setup.
# Run from this folder:  powershell -ExecutionPolicy Bypass -File build.ps1
$ErrorActionPreference = 'Stop'
$py = 'D:\Irtaza\softwares\studio-venv\Scripts\python.exe'
$iscc = 'D:\Irtaza\softwares\InnoSetup\ISCC.exe'
& $py -m unittest discover -s tests
if ($LASTEXITCODE -ne 0) { throw 'Tests failed' }
& $py -m PyInstaller --noconfirm --clean --windowed --name ManzilStudio --icon manzil.ico `
    --add-data "manzil_studio\manzil.png;." --workpath D:\Irtaza\softwares\studio-build --distpath dist run_studio.py
if ($LASTEXITCODE -ne 0) { throw 'PyInstaller failed' }
& $iscc installer.iss
if ($LASTEXITCODE -ne 0) { throw 'Inno Setup failed' }
Get-Item installer-output\*.exe
