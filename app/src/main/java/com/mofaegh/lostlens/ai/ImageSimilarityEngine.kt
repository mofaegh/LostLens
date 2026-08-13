package com.mofaegh.lostlens.ai

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.components.containers.Embedding
import com.google.mediapipe.tasks.components.utils.CosineSimilarity
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.imageembedder.ImageEmbedder

class ImageSimilarityEngine(
    context: Context
) : AutoCloseable {

    private val appContext =
        context.applicationContext

    private val imageEmbedder: ImageEmbedder

    init {

        val baseOptions =
            BaseOptions.builder()
                .setModelAssetPath(MODEL_NAME)
                .build()

        val options =
            ImageEmbedder.ImageEmbedderOptions
                .builder()
                .setBaseOptions(baseOptions)
                .setQuantize(false)
                .build()

        imageEmbedder =
            ImageEmbedder.createFromOptions(
                appContext,
                options
            )

        Log.d(
            TAG,
            "ImageEmbedder model loaded successfully"
        )
    }

    fun createEmbeddingFromUri(
        uri: Uri
    ): Embedding {

        val mpImage =
            BitmapImageBuilder(
                appContext,
                uri
            ).build()

        return try {

            createEmbedding(
                mpImage
            )

        } finally {

            mpImage.close()
        }
    }

    fun createEmbeddingFromBitmap(
        bitmap: Bitmap
    ): Embedding {

        val argbBitmap: Bitmap =
            if (
                bitmap.config ==
                Bitmap.Config.ARGB_8888
            ) {

                bitmap

            } else {

                bitmap.copy(
                    Bitmap.Config.ARGB_8888,
                    false
                ) ?: error(
                    "Could not convert candidate bitmap to ARGB_8888."
                )
            }

        val mpImage =
            BitmapImageBuilder(
                argbBitmap
            ).build()

        return try {

            createEmbedding(
                mpImage
            )

        } finally {

            mpImage.close()

            if (
                argbBitmap !== bitmap
            ) {
                argbBitmap.recycle()
            }
        }
    }

    private fun createEmbedding(
        mpImage: MPImage
    ): Embedding {

        val result =
            imageEmbedder.embed(
                mpImage
            )

        val embeddings =
            result
                .embeddingResult()
                .embeddings()

        require(
            embeddings.isNotEmpty()
        ) {
            "ImageEmbedder returned no embeddings."
        }

        return embeddings.first()
    }

    fun cosineSimilarity(
        reference: Embedding,
        candidate: Embedding
    ): Float {

        return CosineSimilarity
            .compute(
                reference,
                candidate
            )
            .toFloat()
    }

    override fun close() {

        imageEmbedder.close()

        Log.d(
            TAG,
            "ImageEmbedder closed"
        )
    }

    companion object {

        private const val TAG =
            "LostLensAI"

        private const val MODEL_NAME =
            "mobilenet_v3_small.tflite"
    }
}