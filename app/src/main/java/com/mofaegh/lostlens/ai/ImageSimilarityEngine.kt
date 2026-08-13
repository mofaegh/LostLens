package com.mofaegh.lostlens.ai

import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.mediapipe.framework.image.BitmapImageBuilder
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
                .setModelAssetPath(
                    MODEL_NAME
                )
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

        try {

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

        } finally {

            mpImage.close()
        }
    }

    fun cosineSimilarity(
        first: Embedding,
        second: Embedding
    ): Float {

        return CosineSimilarity
            .compute(
                first,
                second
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