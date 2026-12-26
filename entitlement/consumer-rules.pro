# Consumer ProGuard rules for :entitlement
# Optional compileOnly bridges to :iads and :ipay; suppress R8 missing-class warnings
# for host apps that integrate :entitlement without one or both of those modules.
-dontwarn com.robining.games.ads.**
-dontwarn com.robining.games.ipay.**
