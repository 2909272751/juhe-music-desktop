// 聚合音乐桌面版启动器（Windows GUI 子系统，无控制台窗口）
// 由 scripts\build.ps1 用 .NET Framework 自带的 csc.exe 编译为 JuheMusic.exe：
// 找到同目录的 runtime\bin\javaw.exe，以 -jar app\app.jar 启动主程序，透传命令行参数，工作目录设为 exe 所在目录。
using System;
using System.Diagnostics;
using System.IO;
using System.Windows.Forms;

[assembly: System.Reflection.AssemblyTitle("聚合音乐")]
[assembly: System.Reflection.AssemblyProduct("聚合音乐")]
[assembly: System.Reflection.AssemblyCompany("Juhe Music")]
[assembly: System.Reflection.AssemblyFileVersion("0.2.1.0")]
[assembly: System.Reflection.AssemblyVersion("0.2.1.0")]
[assembly: System.Reflection.AssemblyDescription("聚合音乐 Windows 桌面版启动器")]

static class JuheMusicLauncher
{
    [STAThread]
    static int Main(string[] args)
    {
        string dir = AppDomain.CurrentDomain.BaseDirectory;
        string javaw = Path.Combine(dir, "runtime", "bin", "javaw.exe");
        string jar = Path.Combine(dir, "app", "app.jar");
        if (!File.Exists(javaw) || !File.Exists(jar))
        {
            MessageBox.Show("未找到 runtime\\bin\\javaw.exe 或 app\\app.jar，请完整解压发行包后再运行。", "聚合音乐", MessageBoxButtons.OK, MessageBoxIcon.Error);
            return 1;
        }
        var sb = new System.Text.StringBuilder();
        sb.Append("-Dfile.encoding=UTF-8 -Xmx1g -jar \"").Append(jar).Append("\"");
        foreach (string a in args)
        {
            sb.Append(" \"");
            sb.Append(a.Replace("\"", "\\\""));
            sb.Append("\"");
        }
        var psi = new ProcessStartInfo(javaw, sb.ToString());
        psi.WorkingDirectory = dir;
        psi.UseShellExecute = false;
        try
        {
            Process.Start(psi);
            return 0;
        }
        catch (Exception ex)
        {
            MessageBox.Show("启动失败：" + ex.Message, "聚合音乐", MessageBoxButtons.OK, MessageBoxIcon.Error);
            return 2;
        }
    }
}

