package com.pdflab.app.feature.catalog

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.BrandingWatermark
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoAwesomeMosaic
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.Numbers
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PhotoSizeSelectLarge
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Reorder
import androidx.compose.material.icons.rounded.Rotate90DegreesCw
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Transform
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewStream
import androidx.compose.ui.graphics.vector.ImageVector
import com.pdflab.app.R

enum class ToolCategory(
    @param:StringRes val titleRes: Int,
    @param:StringRes val descriptionRes: Int,
    val icon: ImageVector
) {
    PDF(R.string.category_pdf, R.string.category_pdf_desc, Icons.Rounded.Description),
    IMAGE(R.string.category_image, R.string.category_image_desc, Icons.Rounded.Image),
    CONVERT(R.string.category_convert, R.string.category_convert_desc, Icons.Rounded.SwapHoriz)
}

object ToolIds {
    const val PDF_EDIT = "pdf_edit"
    const val PDF_MERGE = "pdf_merge"
    const val PDF_SPLIT = "pdf_split"
    const val PDF_ORGANIZE = "pdf_organize"
    const val PDF_MULTI_UP = "pdf_multi_up"
    const val PDF_COMPRESS = "pdf_compress"
    const val PDF_PROTECT = "pdf_protect"
    const val PDF_UNLOCK = "pdf_unlock"
    const val PDF_WATERMARK = "pdf_watermark"
    const val PDF_PAGE_NUMBERS = "pdf_page_numbers"
    const val PDF_SIGN = "pdf_sign"
    const val PDF_FROM_IMAGES = "pdf_from_images"
    const val PDF_TO_IMAGES = "pdf_to_images"
    const val PDF_EXTRACT_TEXT = "pdf_extract_text"
    const val PDF_EXTRACT_IMAGES = "pdf_extract_images"
    const val PDF_SCAN = "pdf_scan"

    const val IMG_CONVERT = "img_convert"
    const val IMG_COMPRESS = "img_compress"
    const val IMG_RESIZE = "img_resize"
    const val IMG_CROP = "img_crop"
    const val IMG_ROTATE = "img_rotate"
    const val IMG_BATCH = "img_batch"
    const val IMG_STRIP_EXIF = "img_strip_exif"
    const val IMG_WATERMARK = "img_watermark"
    const val IMG_COLLAGE = "img_collage"
    const val IMG_OCR = "img_ocr"
    const val IMAGE_BG_REMOVE = "image_bg_remove"
    const val IMAGE_STITCH = "image_stitch"
    const val IMAGE_GRID_SPLIT = "image_grid_split"
    const val IMAGE_CIRCLE_CROP = "image_circle_crop"
    const val IMAGE_METADATA = "image_metadata"

    const val CONV_TXT_PDF = "conv_txt_pdf"
    const val CONV_MD_PDF = "conv_md_pdf"
    const val CONV_HTML_PDF = "conv_html_pdf"
    const val CONV_TABLE = "conv_table"
    const val CONVERT_IMAGE_TO_ICO = "convert_image_to_ico"
    const val TEXT_DIFF = "text_diff"
    const val TEXT_COUNTER = "text_counter"
    const val CONV_ZIP_CREATE = "conv_zip_create"
    const val CONV_ZIP_EXTRACT = "conv_zip_extract"

    const val QR_GENERATE = "qr_generate"
    const val QR_SCAN = "qr_scan"
}

data class ToolDefinition(
    val id: String,
    val category: ToolCategory,
    @param:StringRes val titleRes: Int,
    @param:StringRes val descriptionRes: Int,
    val keywords: List<String>,
    val icon: ImageVector,
    val acceptedMimeTypes: List<String> = listOf("*/*"),
    val supportsMultipleInputs: Boolean = false
)

/**
 * Registry of implemented, real tools only (never placeholders).
 */
object ToolCatalog {

    val tools: List<ToolDefinition> = listOf(
        // Phase 7: Unified Edit PDF Studio
        ToolDefinition(
            id = ToolIds.PDF_EDIT,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_edit_title,
            descriptionRes = R.string.tool_pdf_edit_desc,
            keywords = listOf(
                "edit", "annotate", "highlight", "draw", "redact", "stamp", "watermark", "sign", "pdf",
                "تعديل", "تظليل", "كتابة", "طمس", "توقيع"
            ),
            icon = Icons.Rounded.EditNote,
            acceptedMimeTypes = listOf("application/pdf")
        ),
        // Phase 2: PDF tools
        ToolDefinition(
            id = ToolIds.PDF_MERGE,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_merge_title,
            descriptionRes = R.string.tool_pdf_merge_desc,
            keywords = listOf("merge", "combine", "join", "pdf", "دمج"),
            icon = Icons.Rounded.Merge,
            acceptedMimeTypes = listOf("application/pdf"),
            supportsMultipleInputs = true
        ),
        ToolDefinition(
            id = ToolIds.PDF_SPLIT,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_split_title,
            descriptionRes = R.string.tool_pdf_split_desc,
            keywords = listOf("split", "extract pages", "range", "pdf", "تقسيم"),
            icon = Icons.AutoMirrored.Rounded.CallSplit,
            acceptedMimeTypes = listOf("application/pdf")
        ),
        ToolDefinition(
            id = ToolIds.PDF_ORGANIZE,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_organize_title,
            descriptionRes = R.string.tool_pdf_organize_desc,
            keywords = listOf("reorder", "rotate", "delete", "pages", "organize", "ترتيب", "تدوير", "حذف"),
            icon = Icons.Rounded.Reorder,
            acceptedMimeTypes = listOf("application/pdf")
        ),
        ToolDefinition(
            id = ToolIds.PDF_MULTI_UP,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_multi_up_title,
            descriptionRes = R.string.tool_pdf_multi_up_desc,
            keywords = listOf(
                "multi-up", "nup", "invoice", "imposition", "grid", "sheets", "print", "cut lines", "pdf",
                "طباعة متعددة", "فواتير", "تجميع", "شبكة"
            ),
            icon = Icons.Rounded.Dashboard,
            acceptedMimeTypes = listOf("application/pdf", "image/*"),
            supportsMultipleInputs = true
        ),
        ToolDefinition(
            id = ToolIds.PDF_COMPRESS,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_compress_title,
            descriptionRes = R.string.tool_pdf_compress_desc,
            keywords = listOf("compress", "shrink", "optimize", "size", "pdf", "ضغط"),
            icon = Icons.Rounded.Compress,
            acceptedMimeTypes = listOf("application/pdf")
        ),
        ToolDefinition(
            id = ToolIds.PDF_PROTECT,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_protect_title,
            descriptionRes = R.string.tool_pdf_protect_desc,
            keywords = listOf("password", "lock", "encrypt", "protect", "pdf", "كلمة مرور", "تشفير"),
            icon = Icons.Rounded.Lock,
            acceptedMimeTypes = listOf("application/pdf")
        ),
        ToolDefinition(
            id = ToolIds.PDF_UNLOCK,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_unlock_title,
            descriptionRes = R.string.tool_pdf_unlock_desc,
            keywords = listOf("unlock", "decrypt", "remove password", "pdf", "إزالة كلمة المرور"),
            icon = Icons.Rounded.LockOpen,
            acceptedMimeTypes = listOf("application/pdf")
        ),
        ToolDefinition(
            id = ToolIds.PDF_WATERMARK,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_watermark_title,
            descriptionRes = R.string.tool_pdf_watermark_desc,
            keywords = listOf("watermark", "stamp", "logo", "pdf", "علامة مائية"),
            icon = Icons.AutoMirrored.Rounded.BrandingWatermark,
            acceptedMimeTypes = listOf("application/pdf")
        ),
        ToolDefinition(
            id = ToolIds.PDF_PAGE_NUMBERS,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_page_numbers_title,
            descriptionRes = R.string.tool_pdf_page_numbers_desc,
            keywords = listOf("page numbers", "numbering", "footer", "header", "ترقيم"),
            icon = Icons.Rounded.FormatListNumbered,
            acceptedMimeTypes = listOf("application/pdf")
        ),
        ToolDefinition(
            id = ToolIds.PDF_SIGN,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_sign_title,
            descriptionRes = R.string.tool_pdf_sign_desc,
            keywords = listOf("sign", "signature", "draw", "pdf", "توقيع"),
            icon = Icons.Rounded.Draw,
            acceptedMimeTypes = listOf("application/pdf")
        ),
        ToolDefinition(
            id = ToolIds.PDF_FROM_IMAGES,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_from_images_title,
            descriptionRes = R.string.tool_pdf_from_images_desc,
            keywords = listOf("images to pdf", "photos", "jpg", "png", "pdf", "صور إلى pdf"),
            icon = Icons.Rounded.PhotoLibrary,
            acceptedMimeTypes = listOf("image/*"),
            supportsMultipleInputs = true
        ),
        ToolDefinition(
            id = ToolIds.PDF_TO_IMAGES,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_to_images_title,
            descriptionRes = R.string.tool_pdf_to_images_desc,
            keywords = listOf("pdf to images", "render", "png", "jpg", "webp", "pdf إلى صور"),
            icon = Icons.Rounded.Collections,
            acceptedMimeTypes = listOf("application/pdf")
        ),
        ToolDefinition(
            id = ToolIds.PDF_EXTRACT_TEXT,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_extract_text_title,
            descriptionRes = R.string.tool_pdf_extract_text_desc,
            keywords = listOf("extract text", "txt", "copy text", "pdf", "استخراج النص"),
            icon = Icons.Rounded.TextFields,
            acceptedMimeTypes = listOf("application/pdf")
        ),
        ToolDefinition(
            id = ToolIds.PDF_EXTRACT_IMAGES,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_extract_images_title,
            descriptionRes = R.string.tool_pdf_extract_images_desc,
            keywords = listOf("extract images", "pictures", "embedded", "pdf", "استخراج الصور"),
            icon = Icons.Rounded.Image,
            acceptedMimeTypes = listOf("application/pdf")
        ),
        ToolDefinition(
            id = ToolIds.PDF_SCAN,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_scan_title,
            descriptionRes = R.string.tool_pdf_scan_desc,
            keywords = listOf("scan", "camera", "document", "perspective", "pdf", "مسح ضوئي"),
            icon = Icons.Rounded.DocumentScanner,
            acceptedMimeTypes = listOf("image/*")
        ),
        // Phase 3: Image tools
        ToolDefinition(
            id = ToolIds.IMG_CONVERT,
            category = ToolCategory.IMAGE,
            titleRes = R.string.tool_img_convert_title,
            descriptionRes = R.string.tool_img_convert_desc,
            keywords = listOf("convert", "jpg", "png", "webp", "heic", "format", "تحويل الصور"),
            icon = Icons.Rounded.Transform,
            acceptedMimeTypes = listOf("image/*")
        ),
        ToolDefinition(
            id = ToolIds.IMG_COMPRESS,
            category = ToolCategory.IMAGE,
            titleRes = R.string.tool_img_compress_title,
            descriptionRes = R.string.tool_img_compress_desc,
            keywords = listOf("compress", "shrink", "quality", "image", "ضغط الصورة"),
            icon = Icons.Rounded.Compress,
            acceptedMimeTypes = listOf("image/*")
        ),
        ToolDefinition(
            id = ToolIds.IMG_RESIZE,
            category = ToolCategory.IMAGE,
            titleRes = R.string.tool_img_resize_title,
            descriptionRes = R.string.tool_img_resize_desc,
            keywords = listOf("resize", "scale", "dimensions", "width", "height", "تغيير الحجم"),
            icon = Icons.Rounded.PhotoSizeSelectLarge,
            acceptedMimeTypes = listOf("image/*")
        ),
        ToolDefinition(
            id = ToolIds.IMG_CROP,
            category = ToolCategory.IMAGE,
            titleRes = R.string.tool_img_crop_title,
            descriptionRes = R.string.tool_img_crop_desc,
            keywords = listOf("crop", "trim", "cut", "aspect", "قص"),
            icon = Icons.Rounded.Crop,
            acceptedMimeTypes = listOf("image/*")
        ),
        ToolDefinition(
            id = ToolIds.IMG_ROTATE,
            category = ToolCategory.IMAGE,
            titleRes = R.string.tool_img_rotate_title,
            descriptionRes = R.string.tool_img_rotate_desc,
            keywords = listOf("rotate", "flip", "mirror", "turn", "تدوير", "قلب"),
            icon = Icons.Rounded.Rotate90DegreesCw,
            acceptedMimeTypes = listOf("image/*")
        ),
        ToolDefinition(
            id = ToolIds.IMG_BATCH,
            category = ToolCategory.IMAGE,
            titleRes = R.string.tool_img_batch_title,
            descriptionRes = R.string.tool_img_batch_desc,
            keywords = listOf("batch", "bulk", "multiple", "images", "معالجة جماعية"),
            icon = Icons.Rounded.Tune,
            acceptedMimeTypes = listOf("image/*"),
            supportsMultipleInputs = true
        ),
        ToolDefinition(
            id = ToolIds.IMG_STRIP_EXIF,
            category = ToolCategory.IMAGE,
            titleRes = R.string.tool_img_strip_exif_title,
            descriptionRes = R.string.tool_img_strip_exif_desc,
            keywords = listOf("exif", "metadata", "gps", "privacy", "strip", "إزالة بيانات"),
            icon = Icons.Rounded.PrivacyTip,
            acceptedMimeTypes = listOf("image/*")
        ),
        ToolDefinition(
            id = ToolIds.IMG_WATERMARK,
            category = ToolCategory.IMAGE,
            titleRes = R.string.tool_img_watermark_title,
            descriptionRes = R.string.tool_img_watermark_desc,
            keywords = listOf("watermark", "logo", "stamp", "photo", "علامة مائية"),
            icon = Icons.AutoMirrored.Rounded.BrandingWatermark,
            acceptedMimeTypes = listOf("image/*")
        ),
        ToolDefinition(
            id = ToolIds.IMG_COLLAGE,
            category = ToolCategory.IMAGE,
            titleRes = R.string.tool_img_collage_title,
            descriptionRes = R.string.tool_img_collage_desc,
            keywords = listOf("collage", "grid", "combine", "photos", "كولاج"),
            icon = Icons.Rounded.AutoAwesomeMosaic,
            acceptedMimeTypes = listOf("image/*"),
            supportsMultipleInputs = true
        ),
        ToolDefinition(
            id = ToolIds.IMG_OCR,
            category = ToolCategory.IMAGE,
            titleRes = R.string.tool_img_ocr_title,
            descriptionRes = R.string.tool_img_ocr_desc,
            keywords = listOf("ocr", "text", "arabic", "english", "scan text", "قراءة النص"),
            icon = Icons.Rounded.TextFields,
            acceptedMimeTypes = listOf("image/*")
        ),
        // Phase 8: Curated Image Studio tools
        ToolDefinition(
            id = ToolIds.IMAGE_BG_REMOVE,
            category = ToolCategory.IMAGE,
            titleRes = R.string.tool_image_bg_remove_title,
            descriptionRes = R.string.tool_image_bg_remove_desc,
            keywords = listOf(
                "background remover", "remove bg", "cutout", "transparent", "png", "id photo", "passport",
                "إزالة الخلفية", "تفريغ", "صورة هوية", "جواز"
            ),
            icon = Icons.Rounded.AutoAwesome,
            acceptedMimeTypes = listOf("image/*")
        ),
        ToolDefinition(
            id = ToolIds.IMAGE_STITCH,
            category = ToolCategory.IMAGE,
            titleRes = R.string.tool_image_stitch_title,
            descriptionRes = R.string.tool_image_stitch_desc,
            keywords = listOf(
                "stitch", "join", "vertical", "horizontal", "long screenshot", "strip", "collage",
                "دمج الصور", "شريط", "طولي", "عرضي"
            ),
            icon = Icons.Rounded.ViewStream,
            acceptedMimeTypes = listOf("image/*"),
            supportsMultipleInputs = true
        ),
        ToolDefinition(
            id = ToolIds.IMAGE_GRID_SPLIT,
            category = ToolCategory.IMAGE,
            titleRes = R.string.tool_image_grid_split_title,
            descriptionRes = R.string.tool_image_grid_split_desc,
            keywords = listOf(
                "grid", "split", "carousel", "slice", "tiles", "instagram", "zip",
                "تقسيم الصورة", "شبكة", "كاروسيل", "شرائح"
            ),
            icon = Icons.Rounded.GridOn,
            acceptedMimeTypes = listOf("image/*")
        ),
        ToolDefinition(
            id = ToolIds.IMAGE_CIRCLE_CROP,
            category = ToolCategory.IMAGE,
            titleRes = R.string.tool_image_circle_crop_title,
            descriptionRes = R.string.tool_image_circle_crop_desc,
            keywords = listOf(
                "profile picture", "avatar", "circle crop", "round", "ring", "border", "png",
                "قص صورة بروفايل", "صورة شخصية", "دائري"
            ),
            icon = Icons.Rounded.AccountCircle,
            acceptedMimeTypes = listOf("image/*")
        ),
        ToolDefinition(
            id = ToolIds.IMAGE_METADATA,
            category = ToolCategory.IMAGE,
            titleRes = R.string.tool_image_metadata_title,
            descriptionRes = R.string.tool_image_metadata_desc,
            keywords = listOf(
                "exif", "metadata", "inspector", "viewer", "gps", "location", "privacy", "strip",
                "بيانات وصفية", "فحص", "موقع", "خصوصية"
            ),
            icon = Icons.Rounded.Info,
            acceptedMimeTypes = listOf("image/*")
        ),
        // Phase 4: Conversion tools
        ToolDefinition(
            id = ToolIds.CONV_TXT_PDF,
            category = ToolCategory.CONVERT,
            titleRes = R.string.tool_conv_txt_pdf_title,
            descriptionRes = R.string.tool_conv_txt_pdf_desc,
            keywords = listOf("txt", "text", "pdf", "document", "نص"),
            icon = Icons.Rounded.Description,
            acceptedMimeTypes = listOf("text/plain", "*/*")
        ),
        ToolDefinition(
            id = ToolIds.CONV_MD_PDF,
            category = ToolCategory.CONVERT,
            titleRes = R.string.tool_conv_md_pdf_title,
            descriptionRes = R.string.tool_conv_md_pdf_desc,
            keywords = listOf("markdown", "md", "pdf", "document"),
            icon = Icons.Rounded.Code,
            acceptedMimeTypes = listOf("text/markdown", "text/plain", "*/*")
        ),
        ToolDefinition(
            id = ToolIds.CONV_HTML_PDF,
            category = ToolCategory.CONVERT,
            titleRes = R.string.tool_conv_html_pdf_title,
            descriptionRes = R.string.tool_conv_html_pdf_desc,
            keywords = listOf("html", "webpage", "pdf"),
            icon = Icons.Rounded.Code,
            acceptedMimeTypes = listOf("text/html", "*/*")
        ),
        ToolDefinition(
            id = ToolIds.CONV_TABLE,
            category = ToolCategory.CONVERT,
            titleRes = R.string.tool_conv_table_title,
            descriptionRes = R.string.tool_conv_table_desc,
            keywords = listOf("csv", "json", "xlsx", "excel", "spreadsheet", "table", "جداول"),
            icon = Icons.Rounded.TableChart,
            acceptedMimeTypes = listOf(
                "text/csv",
                "text/comma-separated-values",
                "application/json",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "*/*"
            )
        ),
        // Phase 8: Curated Convert & Text tools
        ToolDefinition(
            id = ToolIds.CONVERT_IMAGE_TO_ICO,
            category = ToolCategory.CONVERT,
            titleRes = R.string.tool_convert_image_to_ico_title,
            descriptionRes = R.string.tool_convert_image_to_ico_desc,
            keywords = listOf(
                "ico", "favicon", "icon", "windows icon", "png to ico", "jpg to ico",
                "أيقونة", "تحويل إلى ico"
            ),
            icon = Icons.AutoMirrored.Rounded.InsertDriveFile,
            acceptedMimeTypes = listOf("image/*")
        ),
        ToolDefinition(
            id = ToolIds.TEXT_DIFF,
            category = ToolCategory.CONVERT,
            titleRes = R.string.tool_text_diff_title,
            descriptionRes = R.string.tool_text_diff_desc,
            keywords = listOf(
                "diff", "compare", "text diff", "changes", "lines", "txt", "pdf",
                "مقارنة النصوص", "فروق", "تغييرات"
            ),
            icon = Icons.AutoMirrored.Rounded.CompareArrows,
            acceptedMimeTypes = listOf("text/plain", "text/markdown", "application/json", "text/csv", "application/pdf", "*/*")
        ),
        ToolDefinition(
            id = ToolIds.TEXT_COUNTER,
            category = ToolCategory.CONVERT,
            titleRes = R.string.tool_text_counter_title,
            descriptionRes = R.string.tool_text_counter_desc,
            keywords = listOf(
                "word count", "character count", "counter", "reading time", "statistics", "docx", "pdf",
                "عداد الكلمات", "عدد الأحرف", "إحصائيات النص"
            ),
            icon = Icons.Rounded.Numbers,
            acceptedMimeTypes = listOf(
                "text/plain",
                "text/markdown",
                "application/pdf",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "*/*"
            )
        ),
        ToolDefinition(
            id = ToolIds.CONV_ZIP_CREATE,
            category = ToolCategory.CONVERT,
            titleRes = R.string.tool_conv_zip_create_title,
            descriptionRes = R.string.tool_conv_zip_create_desc,
            keywords = listOf("zip", "archive", "compress", "bundle", "ضغط ملفات"),
            icon = Icons.Rounded.FolderZip,
            acceptedMimeTypes = listOf("*/*"),
            supportsMultipleInputs = true
        ),
        ToolDefinition(
            id = ToolIds.CONV_ZIP_EXTRACT,
            category = ToolCategory.CONVERT,
            titleRes = R.string.tool_conv_zip_extract_title,
            descriptionRes = R.string.tool_conv_zip_extract_desc,
            keywords = listOf("unzip", "extract", "zip", "archive", "فك الضغط"),
            icon = Icons.Rounded.Archive,
            acceptedMimeTypes = listOf("application/zip", "application/x-zip-compressed", "*/*")
        ),
        // Phase 5: Extras (QR tools)
        ToolDefinition(
            id = ToolIds.QR_GENERATE,
            category = ToolCategory.CONVERT,
            titleRes = R.string.tool_qr_generate_title,
            descriptionRes = R.string.tool_qr_generate_desc,
            keywords = listOf("qr", "qrcode", "barcode", "wifi", "link", "svg", "png", "رمز", "إنشاء"),
            icon = Icons.Rounded.QrCode2,
            acceptedMimeTypes = emptyList()
        ),
        ToolDefinition(
            id = ToolIds.QR_SCAN,
            category = ToolCategory.CONVERT,
            titleRes = R.string.tool_qr_scan_title,
            descriptionRes = R.string.tool_qr_scan_desc,
            keywords = listOf("qr", "scan", "scanner", "barcode", "camera", "decode", "مسح", "قراءة"),
            icon = Icons.Rounded.QrCodeScanner,
            acceptedMimeTypes = listOf("image/*")
        )
    )

    fun toolsIn(category: ToolCategory): List<ToolDefinition> =
        tools.filter { it.category == category }

    fun findById(id: String): ToolDefinition? =
        tools.firstOrNull { it.id == id }

    fun search(
        query: String,
        resolveString: (Int) -> String
    ): List<ToolDefinition> {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return emptyList()
        return tools.filter { tool ->
            resolveString(tool.titleRes).lowercase().contains(needle) ||
                resolveString(tool.descriptionRes).lowercase().contains(needle) ||
                tool.keywords.any { it.lowercase().contains(needle) }
        }
    }
}
