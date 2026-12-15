package com.ridetalk.pairing

/** The symbol on a rider's profile picture. [Initial] shows the first letter of their name. */
enum class PicIcon(val code: Char) {
    Initial('0'), Motorcycle('m'), Headset('h'), Bolt('b'), Star('s'), Heart('v'), Flag('f'),
    Mountain('t'), Music('n'), Face('a'), ThumbUp('u'), Wrench('w'), Pin('p'),
    Helmet('H'), Speedometer('D'), Fuel('F'), Map('M'), Compass('X'), Navigation('N'),
    Fire('e'), Trophy('z'), Paw('P'), Sun('y'), Moon('o'), Cloud('c'),
    Snow('S'), Drop('j'), Leaf('l'), Coffee('C'), Gamepad('G'), Rocket('R'),
    Globe('g'), Shield('d'), Diamond('k'), Bicycle('B'), Car('A'), Camera('Z'),
    Smile('Y'), Tree('T'), Anchor('r');

    companion object {
        fun of(c: Char) = entries.firstOrNull { it.code == c }
    }
}

/** The background colour of a profile picture, as 0xAARRGGBB. */
enum class PicColor(val code: Char, val argb: Long) {
    Lime('l', 0xFF7CB518), Green('g', 0xFF2E9E5B), Teal('t', 0xFF00897B), Blue('b', 0xFF1E88E5),
    Indigo('i', 0xFF3949AB), Purple('p', 0xFF8E24AA), Pink('k', 0xFFD81B60), Red('r', 0xFFE53935),
    Orange('o', 0xFFF4511E), Amber('a', 0xFFFFB300), Brown('w', 0xFF6D4C41), Slate('s', 0xFF546E7A);

    /** True when black text reads better than white on this colour (WCAG relative luminance). */
    val isLight: Boolean
        get() {
            fun ch(shift: Int): Double {
                val c = ((argb shr shift) and 0xFF) / 255.0
                return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
            }
            val l = 0.2126 * ch(16) + 0.7152 * ch(8) + 0.0722 * ch(0)
            // Contrast with white is (1.05)/(l+0.05), with black (l+0.05)/0.05: pick the larger.
            return (l + 0.05) / 0.05 > 1.05 / (l + 0.05)
        }

    companion object {
        fun of(c: Char) = entries.firstOrNull { it.code == c }
    }
}

/**
 * A rider's profile picture: an icon on a colour, chosen in Settings.
 * Sent to the partner's phone as two characters (icon code, colour code) inside the Nearby endpoint info.
 */
data class ProfilePic(val icon: PicIcon = PicIcon.Initial, val color: PicColor = PicColor.Lime) {
    fun encode(): String = "${icon.code}${color.code}"

    companion object {
        fun decode(s: String?): ProfilePic? {
            if (s == null || s.length != 2) return null
            val icon = PicIcon.of(s[0]) ?: return null
            val color = PicColor.of(s[1]) ?: return null
            return ProfilePic(icon, color)
        }
    }
}
