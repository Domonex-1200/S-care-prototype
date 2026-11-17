param()
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing
$projectRoot = Split-Path -Parent $PSScriptRoot
$destination = Join-Path $projectRoot '.env.smtp'
$form = New-Object System.Windows.Forms.Form
$form.Text = 'S-care - Gmail SMTP setup'
$form.Size = New-Object System.Drawing.Size(525,280)
$form.StartPosition = 'CenterScreen'
$form.TopMost = $true
$form.FormBorderStyle = 'FixedDialog'
$form.MaximizeBox = $false
$intro = New-Object System.Windows.Forms.Label
$intro.Text = "Enter a Gmail APP PASSWORD, not your Google account password.`nStored only in the local private .env.smtp file. Never sent to chat."
$intro.Location = New-Object System.Drawing.Point(18,16)
$intro.Size = New-Object System.Drawing.Size(480,42)
$form.Controls.Add($intro)
$emailLabel = New-Object System.Windows.Forms.Label
$emailLabel.Text = 'Gmail address'
$emailLabel.Location = New-Object System.Drawing.Point(18,74)
$form.Controls.Add($emailLabel)
$email = New-Object System.Windows.Forms.TextBox
$email.Location = New-Object System.Drawing.Point(155,70)
$email.Width = 325
$form.Controls.Add($email)
$passwordLabel = New-Object System.Windows.Forms.Label
$passwordLabel.Text = 'App password'
$passwordLabel.Location = New-Object System.Drawing.Point(18,113)
$form.Controls.Add($passwordLabel)
$password = New-Object System.Windows.Forms.TextBox
$password.Location = New-Object System.Drawing.Point(155,109)
$password.Width = 325
$password.UseSystemPasswordChar = $true
$form.Controls.Add($password)
$status = New-Object System.Windows.Forms.Label
$status.Location = New-Object System.Drawing.Point(18,148)
$status.Size = New-Object System.Drawing.Size(470,34)
$form.Controls.Add($status)
$save = New-Object System.Windows.Forms.Button
$save.Text = 'Save locally'
$save.Location = New-Object System.Drawing.Point(355,190)
$save.Width = 125
$form.Controls.Add($save)
$form.AcceptButton = $save
$save.Add_Click({
    try {
        $address = $email.Text.Trim()
        $parsed = New-Object System.Net.Mail.MailAddress($address)
        if ($parsed.Address -ne $address -or $address -match '[\r\n]') { throw 'Enter the email address only.' }
        $appPassword = $password.Text.Replace(' ', '')
        if ($appPassword.Length -ne 16 -or $appPassword -match '\s') { throw 'Use the 16-character Gmail app password.' }
        # Create/restrict the file before writing any credentials. Do not change the existing .env.
        if (-not (Test-Path -LiteralPath $destination)) { [System.IO.File]::WriteAllText($destination, '') }
        $acl = New-Object System.Security.AccessControl.FileSecurity
        $acl.SetAccessRuleProtection($true, $false)
        $owner = [System.Security.Principal.WindowsIdentity]::GetCurrent().User
        $acl.SetOwner($owner)
        $acl.AddAccessRule((New-Object System.Security.AccessControl.FileSystemAccessRule($owner, 'FullControl', 'Allow')))
        $system = New-Object System.Security.Principal.SecurityIdentifier('S-1-5-18')
        $acl.AddAccessRule((New-Object System.Security.AccessControl.FileSystemAccessRule($system, 'FullControl', 'Allow')))
        Set-Acl -LiteralPath $destination -AclObject $acl
        $content = @("SMTP_HOST=smtp.gmail.com", "SMTP_PORT=587", "SMTP_FROM=$address",
            "SMTP_USERNAME=$address", "SMTP_PASSWORD=$appPassword", "SMTP_STARTTLS=true", "SMTP_SSL=false") -join "`n"
        [System.IO.File]::WriteAllText($destination, $content + "`n", (New-Object System.Text.UTF8Encoding($false)))
        $password.Clear()
        $form.DialogResult = [System.Windows.Forms.DialogResult]::OK
        $form.Close()
    } catch {
        $status.Text = 'Could not save. Check the Gmail address, app password and file permissions.'
    }
})
[void]$form.ShowDialog()
$form.Dispose()
