# ColorPicker

ColorPicker is a client-side mod for Minecraft 1.7.10 that finds blocks by color and builds block gradients.

## Features

| Feature | Description |
| --- | --- |
| Color Picker | Pick a color with RGB, HSB, hex, or the eyedropper. |
| Block matching | Find up to 100 matches among vanilla and modded blocks using the active resource pack and an adjustable tolerance. |
| Block filters | Narrow matches by shape, collision, opacity, texture uniformity, contrast, pattern, tile entities, falling behaviour, or recipe availability. |
| Gradient Helper | Fill gaps between input blocks and cycle through alternatives. Apply the gradient to your hotbar in Creative or Creative+. |
| NEI integration | Sample blocks or use them as gradient inputs directly from Not Enough Items. |

To search by texture layout, drop a block onto the eyedropper or right-click the eyedropper to sample the block you aimed at. Set **Pattern tolerance** to **Rough**, **Close**, or **Exact**. **Any** is the default and accepts every layout. Use **Color tolerance** and **Texture type** to narrow the same search by color and texture category.

## How block searches load

The color and texture-pattern index warms up in the background after your chunk has loaded and the world has had two seconds to settle. The client captures block metadata in short batches. Low-priority workers decode textures and assemble each variant as its textures become ready. The scan can continue while the pause menu is open.

Opening either tool speeds up the scan. Matches appear as blocks are discovered. Set `B:indexOnWorldJoin=false` in `config/colorpicker.cfg` (or `config/colourpicker.cfg` on older installs) to start scanning when you open either tool.

`logs/latest.log` reports when indexing starts, progress about every 15 seconds while scanning, and the final variant count and elapsed time. The total includes any pauses.

When you sample a block and select **Rough**, **Close**, or **Exact**, the picker compares it with the patterns already indexed. The picker remembers your sample when you reopen it in the same world.

## License

[MIT License](LICENSE)
