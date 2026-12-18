import sh.ocx.sdk.PublicEnv

ocx {
    session {
        put(PublicEnv.OCX_MIRRORS, providers.environmentVariable("CORP_OCX_MIRRORS"))
        put(PublicEnv.OCX_PATCHES, """{"registry": "patches.example.com/rules"}""")
    }
}
