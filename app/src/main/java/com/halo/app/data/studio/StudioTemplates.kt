package com.halo.app.data.studio

enum class StudioPreset { BLANK, SQUARE, POSTCARD, PORTRAIT, CANVAS_POSTER }

/** Small local templates, made from the same editable layers rather than pre-rendered assets. */
object StudioTemplates {
    fun document(preset: StudioPreset, heading: String): StudioDocument {
        require(heading.isNotBlank() && heading.length <= 120)
        val (width, height) = when (preset) {
            StudioPreset.CANVAS_POSTER -> StudioDocument.POSTER_WIDTH to StudioDocument.POSTER_HEIGHT
            StudioPreset.POSTCARD -> 1536 to 1024
            StudioPreset.PORTRAIT -> 1080 to 1920
            else -> 1024 to 1024
        }
        val layers = mutableListOf<StudioLayer>()
        fun oval(x: Int, y: Int, w: Int, h: Int, rgb: Int) {
            layers += StudioLayer(name = "${heading.take(112)} · ${layers.size + 1}", kind = StudioLayerKind.ELLIPSE,
                bounds = StudioRect(x, y, w, h), color = 0xff000000.toInt() or rgb)
        }
        val background = when (preset) {
            StudioPreset.SQUARE -> {
                // Overlapping petals sit below the headline.
                oval(-135, 375, 640, 640, 0x6149cc)
                oval(155, 275, 640, 640, 0xfd8067)
                oval(510, 430, 640, 640, 0xfaba3a)
                oval(290, 550, 590, 590, 0x24316c)
                oval(345, 525, 245, 245, 0xffedd5)
                0xfff9eddb.toInt()
            }
            StudioPreset.POSTCARD -> {
                // The sun remains circular on the 3:2 artboard.
                oval(630, 195, 220, 330, 0xff784d)
                oval(-215, 415, 1050, 900, 0x6daaa6)
                oval(300, 505, 1100, 800, 0x286976)
                oval(-395, 665, 1220, 750, 0x123d51)
                0xffffe7c7.toInt()
            }
            StudioPreset.PORTRAIT -> {
                oval(-180, 315, 1360, 765, 0x5848aa)
                oval(45, 445, 995, 560, 0xe486ad)
                oval(185, 555, 760, 428, 0xffad6b)
                oval(330, 685, 480, 270, 0xffedb5)
                0xff25234e.toInt()
            }
            StudioPreset.CANVAS_POSTER -> {
                oval(240, 300, 640, 480, 0xffa754)
                layers += StudioLayer(name = "Accent", kind = StudioLayerKind.RECTANGLE,
                    bounds = StudioRect(70, 860, 860, 25), color = 0xff286976.toInt())
                0xffffedda.toInt()
            }
            StudioPreset.BLANK -> return StudioDocument()
        }
        val headline = StudioLayer(name = heading, kind = StudioLayerKind.TEXT, bounds = StudioRect(70, 65, 860, 225),
            text = heading, fontSize = if (preset == StudioPreset.PORTRAIT) 110 else 78,
            color = if (preset == StudioPreset.PORTRAIT) 0xffffedcf.toInt() else 0xff132c42.toInt())
        return StudioDocument(width, height, background = background, layers = layers + headline,
            selectedLayerId = headline.id, fixedPoster = preset == StudioPreset.CANVAS_POSTER).also(StudioDocument::requireValid)
    }
}
