export const MAX_IMAGE_BYTES = 12 * 1024 * 1024
export const MAX_IMAGE_DIMENSION = 4096

export async function validateImageFile(file: File): Promise<string | null> {
  if (!['image/jpeg', 'image/png'].includes(file.type))
    return 'Images must be JPEG or PNG files.'
  if (file.size > MAX_IMAGE_BYTES) return 'Each image must be 12 MB or smaller.'
  const header = new Uint8Array(await file.slice(0, 4).arrayBuffer())
  const png =
    header.length === 4 &&
    header[0] === 0x89 &&
    header[1] === 0x50 &&
    header[2] === 0x4e &&
    header[3] === 0x47
  const jpeg =
    header.length >= 3 &&
    header[0] === 0xff &&
    header[1] === 0xd8 &&
    header[2] === 0xff
  if (
    (file.type === 'image/png' && !png) ||
    (file.type === 'image/jpeg' && !jpeg)
  )
    return 'The file content does not match a valid JPEG or PNG image.'
  const url = URL.createObjectURL(file)
  try {
    const dimensions = await new Promise<{ width: number; height: number }>(
      (resolve, reject) => {
        const image = new Image()
        image.onload = () =>
          resolve({ width: image.width, height: image.height })
        image.onerror = () => reject(new Error('The image could not be read.'))
        image.src = url
      },
    )
    if (
      dimensions.width > MAX_IMAGE_DIMENSION ||
      dimensions.height > MAX_IMAGE_DIMENSION
    )
      return (
        `Images must be ${MAX_IMAGE_DIMENSION}x${MAX_IMAGE_DIMENSION} ` +
        `pixels or smaller. This image is ${dimensions.width}x` +
        `${dimensions.height}.`
      )
  } catch {
    return 'The image could not be read. Please choose a valid JPEG or PNG file.'
  } finally {
    URL.revokeObjectURL(url)
  }
  return null
}
